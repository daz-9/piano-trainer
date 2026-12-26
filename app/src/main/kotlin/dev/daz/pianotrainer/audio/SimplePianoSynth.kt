package dev.daz.pianotrainer.audio

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tanh

/**
 * Instrument family grouping for the built-in voice picker modal.
 */
enum class InstrumentFamily(val displayName: String) {
    PIANO("Acoustic Piano"),
    ORGAN("Organ"),
}

/**
 * Selectable synthesis voice for the built-in offline playback engine.
 */
enum class PianoVoice(
    val displayName: String,
    val subtitle: String,
    val family: InstrumentFamily,
) {
    MDA_PIANO("MDA Piano", "15-keygroup acoustic samples", InstrumentFamily.PIANO),
    PF_SALAMANDER("Salamander", "pfsynth 64-partial physical model", InstrumentFamily.PIANO),
    GRAND("Grand", "Additive stiff-string piano", InstrumentFamily.PIANO),
    FELT("Felt", "Soft muted hammer piano", InstrumentFamily.PIANO),
    ORGAN_PIPE("Pipe Organ", "Cathedral Principal chorus + chiff", InstrumentFamily.ORGAN),
    ORGAN_TONEWHEEL("Tonewheel B3", "9-drawbar Hammond + rotary", InstrumentFamily.ORGAN),
    ;

    fun next(): PianoVoice {
        val all = entries
        return all[(ordinal + 1) % all.size]
    }
}

/**
 * Pure-Kotlin polyphonic additive piano synthesis engine (no Android dependencies),
 * implementing [PianoSynthEngine] so it can be swapped with future engines (e.g. pfsynth, mda Piano).
 *
 * Models acoustic piano timbre via:
 *  - Stiff-string inharmonicity: f_k = k * f_0 * sqrt(1 + B * k^2)
 *  - Pitch-scaled partial counts (richer bass/mid, Nyquist-capped treble) + strike-position shaping
 *  - Per-partial exponential decay (upper partials fade faster than the fundamental)
 *  - Continuous unison string detuning (separate phase accumulator — no wrap buzz)
 *  - Velocity-mapped spectral brightness + filtered wooden hammer-strike transient
 *  - Constant-power stereo panning across the keyboard (bass left -> treble right)
 *  - Sustain pedal (CC 64) deferral
 */
class PianoSynthCore(
    override val sampleRate: Int = 44100,
    val maxVoices: Int = 24,
    voice: PianoVoice = PianoVoice.GRAND,
) : PianoSynthEngine {
    override val id: String
        get() = if (voice == PianoVoice.GRAND) "additive_grand" else "additive_felt"

    override val displayName: String
        get() = if (voice == PianoVoice.GRAND) "Grand" else "Felt"

    @Volatile
    var voice: PianoVoice = voice

    @Volatile
    private var sustainDown: Boolean = false

    private class Voice(
        val pitch: Int,
        val velocityGain: Double,
        val panL: Double,
        val panR: Double,
        val partialCount: Int,
        val phases: DoubleArray,
        val phaseIncs: DoubleArray,
        val partialAmps: DoubleArray,
        val partialEnvs: DoubleArray,
        val partialDecayMults: DoubleArray,
        var unisonPhase: Double = 0.0,
        val unisonPhaseInc: Double,
        var hammerEnv: Double,
        val hammerDecayMult: Double,
        val hammerLpCoeff: Double,
        var hammerLpState: Double = 0.0,
        var noiseSeed: Int,
        var ageSamples: Long = 0L,
        var keyHeld: Boolean = true,
        var releasing: Boolean = false,
        var releaseSamples: Long = 0L,
        var releaseStartEnv: Double = 1.0,
    )

    private val lock = Any()
    private val voices = ArrayList<Voice>(maxVoices)
    private var bodyLpL: Double = 0.0
    private var bodyLpR: Double = 0.0

    fun activeVoiceCount(): Int = synchronized(lock) { voices.size }

    override fun noteOn(pitch: Int, velocity: Int) {
        val clampedPitch = pitch.coerceIn(21, 108)
        val clampedVel = velocity.coerceIn(1, 127)
        val velRatio = clampedVel / 127.0
        val velNorm = velRatio.pow(1.35)
        val brightness = velRatio.pow(0.85)
        val freqHz = midiToHz(clampedPitch)
        val isGrand = voice == PianoVoice.GRAND

        // Natural piano decay: bass strings ring long, treble strings decay quickly.
        val baseDecay = if (isGrand) 4.4 else 3.2
        val decaySeconds = (baseDecay * (0.52).pow((clampedPitch - 21) / 48.0)).coerceIn(0.45, 5.2)
        val baseDecayRate = 4.6 / (decaySeconds * sampleRate)

        // Piano string stiffness (inharmonicity coefficient B increases with pitch).
        val pitchFrac = (clampedPitch - 21) / 87.0
        val inharmonicityB = (0.00012 + 0.00048 * pitchFrac * pitchFrac) * (if (isGrand) 1.0 else 0.7)

        // Pitch-scaled partial count: richer in bass/mid, leaner in high treble.
        val maxPartials = if (isGrand) 14 else 9
        val partialCount = (maxPartials - (pitchFrac * (if (isGrand) 8.0 else 4.0)).toInt())
            .coerceIn(if (isGrand) 6 else 5, maxPartials)

        val phases = DoubleArray(partialCount)
        val phaseIncs = DoubleArray(partialCount)
        val partialAmps = DoubleArray(partialCount)
        val partialEnvs = DoubleArray(partialCount) { 1.0 }
        val partialDecayMults = DoubleArray(partialCount)
        val nyquistLimit = sampleRate * 0.44
        val strikePos = if (isGrand) 0.132 else 0.145 // ~1/7.5 of string length

        for (k in 0 until partialCount) {
            val harmonic = k + 1
            val stretchedHz = harmonic * freqHz * sqrt(1.0 + inharmonicityB * harmonic * harmonic)
            phaseIncs[k] = (2.0 * PI * stretchedHz) / sampleRate.toDouble()
            // Comb-like hammer strike shaping + natural 1/k^alpha rolloff.
            val rolloff = if (isGrand) 1.25 else 1.75
            val strikeShape = if (k == 0) 1.0 else (0.35 + 0.65 * abs(sin(harmonic * PI * strikePos)))
            val baseWeight = (1.0 / harmonic.toDouble().pow(rolloff)) * strikeShape
            // Velocity shapes upper harmonics: soft hits stay warm, loud hits shine.
            val velTilt = if (k == 0) 1.0 else (0.35 + 0.65 * brightness).pow(k * 0.42)
            // Roll off high partials gently in the upper register so treble isn't shrill.
            val regRoll = if (k == 0) 1.0 else (1.0 - 0.42 * pitchFrac).coerceIn(0.45, 1.0)
            partialAmps[k] = if (stretchedHz < nyquistLimit) {
                baseWeight * velTilt * regRoll
            } else {
                0.0
            }
            val decayMult = 1.0 + (harmonic - 1) * (if (isGrand) 0.42 else 0.62)
            partialDecayMults[k] = exp(-baseDecayRate * decayMult)
        }

        // Gentle constant-power stereo spread: bass slightly left, treble slightly right.
        val panPos = ((pitchFrac - 0.5) * 0.72).coerceIn(-0.6, 0.6)
        val angle = (panPos + 1.0) * (PI / 4.0)
        val panL = cos(angle)
        val panR = sin(angle)

        // Unison string detune: subtle acoustic chorus beating (~1.5 cents in Grand, ~0.8 cents in Felt).
        val detuneFactor = if (isGrand) 1.0009 else 1.00045
        val unisonInc = (2.0 * PI * freqHz * detuneFactor) / sampleRate.toDouble()

        // Filtered hammer-strike transient (short percussive wooden/felt thump on onset).
        val hammerDecaySec = if (isGrand) 0.0042 else 0.0055
        val hammerDecayMult = exp(-1.0 / (sampleRate * hammerDecaySec))
        val hammerCutoffHz = if (isGrand) 1900.0 + 1200.0 * brightness else 850.0 + 450.0 * brightness
        val hammerLpCoeff = (1.0 - exp(-2.0 * PI * hammerCutoffHz / sampleRate)).coerceIn(0.02, 0.85)
        val hammerLevel = (if (isGrand) 0.22 else 0.13) * (0.4 + 0.6 * brightness)

        synchronized(lock) {
            // Re-trigger same pitch cleanly if already active.
            voices.removeAll { it.pitch == clampedPitch }
            if (voices.size >= maxVoices) {
                val victimIdx = voices.indices.minWithOrNull(
                    compareBy<Int> { if (voices[it].releasing) 0 else 1 }
                        .thenByDescending { voices[it].ageSamples },
                ) ?: 0
                voices.removeAt(victimIdx)
            }
            voices.add(
                Voice(
                    pitch = clampedPitch,
                    velocityGain = velNorm * (if (isGrand) 0.42 else 0.48),
                    panL = panL,
                    panR = panR,
                    partialCount = partialCount,
                    phases = phases,
                    phaseIncs = phaseIncs,
                    partialAmps = partialAmps,
                    partialEnvs = partialEnvs,
                    partialDecayMults = partialDecayMults,
                    unisonPhaseInc = unisonInc,
                    hammerEnv = hammerLevel,
                    hammerDecayMult = hammerDecayMult,
                    hammerLpCoeff = hammerLpCoeff,
                    noiseSeed = (clampedPitch * 7919 + clampedVel * 104729) xor 0x5A3C19,
                ),
            )
        }
    }

    override fun noteOff(pitch: Int) {
        synchronized(lock) {
            for (v in voices) {
                if (v.pitch == pitch) {
                    v.keyHeld = false
                    if (!sustainDown && !v.releasing) {
                        v.releasing = true
                        v.releaseStartEnv = releaseEnvelopeAt(v)
                        v.releaseSamples = 0L
                    }
                }
            }
        }
    }

    override fun setSustainPedal(down: Boolean) {
        synchronized(lock) {
            sustainDown = down
            if (!down) {
                for (v in voices) {
                    if (!v.keyHeld && !v.releasing) {
                        v.releasing = true
                        v.releaseStartEnv = releaseEnvelopeAt(v)
                        v.releaseSamples = 0L
                    }
                }
            }
        }
    }

    override fun allNotesOff() {
        synchronized(lock) {
            sustainDown = false
            for (v in voices) {
                v.keyHeld = false
                if (!v.releasing) {
                    v.releasing = true
                    v.releaseStartEnv = releaseEnvelopeAt(v)
                    v.releaseSamples = 0L
                }
            }
        }
    }

    override fun clear() {
        synchronized(lock) {
            voices.clear()
            sustainDown = false
            bodyLpL = 0.0
            bodyLpR = 0.0
        }
    }

    override fun renderStereo(left: FloatArray, right: FloatArray): Boolean {
        val frames = minOf(left.size, right.size)
        val attackSamples = (sampleRate * 0.0028).coerceAtLeast(1.0)
        val releaseTotalSamples = (sampleRate * 0.16).coerceAtLeast(1.0)
        val twoPi = 2.0 * PI
        val bodyLpCoeff = (1.0 - exp(-twoPi * 7500.0 / sampleRate)).coerceIn(0.1, 0.95)
        var anyAudible = false

        synchronized(lock) {
            for (i in 0 until frames) {
                if (voices.isEmpty()) {
                    bodyLpL *= 0.995
                    bodyLpR *= 0.995
                    left[i] = 0f
                    right[i] = 0f
                    continue
                }
                var sumL = 0.0
                var sumR = 0.0
                var idx = 0
                while (idx < voices.size) {
                    val v = voices[idx]
                    val env = releaseEnvelopeAt(v, attackSamples, releaseTotalSamples)
                    if (env <= 0.0005 && (v.releasing || v.ageSamples > sampleRate / 10)) {
                        voices.removeAt(idx)
                        continue
                    }

                    // Fundamental + continuous unison string beating
                    val p0 = v.phases[0]
                    val f0Env = v.partialEnvs[0]
                    var sample = (sin(p0) * 0.62 + sin(v.unisonPhase) * 0.38) * v.partialAmps[0] * f0Env
                    v.phases[0] = (p0 + v.phaseIncs[0]).let { if (it >= twoPi) it - twoPi else it }
                    v.unisonPhase = (v.unisonPhase + v.unisonPhaseInc).let { if (it >= twoPi) it - twoPi else it }
                    v.partialEnvs[0] = f0Env * v.partialDecayMults[0]

                    // Upper stiff-string partials with independent per-partial decay
                    for (k in 1 until v.partialCount) {
                        val amp = v.partialAmps[k]
                        if (amp <= 0.0) continue
                        val pk = v.phases[k]
                        val ek = v.partialEnvs[k]
                        sample += sin(pk) * amp * ek
                        var nextP = pk + v.phaseIncs[k]
                        if (nextP >= twoPi) nextP -= twoPi
                        v.phases[k] = nextP
                        v.partialEnvs[k] = ek * v.partialDecayMults[k]
                    }

                    // Filtered percussive hammer-strike thump during initial attack
                    if (v.hammerEnv > 0.001) {
                        var seed = v.noiseSeed
                        seed = seed * 1664525 + 1013904223
                        v.noiseSeed = seed
                        val white = ((seed shr 16) and 0x7FFF) / 16384.0 - 1.0
                        v.hammerLpState += v.hammerLpCoeff * (white - v.hammerLpState)
                        sample += v.hammerLpState * v.hammerEnv
                        v.hammerEnv *= v.hammerDecayMult
                    }

                    val gateEnv = if (v.releasing) {
                        env / v.partialEnvs[0].coerceAtLeast(0.0001)
                    } else {
                        (v.ageSamples / attackSamples).coerceIn(0.0, 1.0)
                    }
                    val out = sample * gateEnv.coerceIn(0.0, 1.0) * v.velocityGain
                    sumL += out * v.panL
                    sumR += out * v.panR

                    v.ageSamples++
                    if (v.releasing) v.releaseSamples++
                    idx++
                }

                bodyLpL += bodyLpCoeff * (sumL - bodyLpL)
                bodyLpR += bodyLpCoeff * (sumR - bodyLpR)
                val outL = bodyLpL.toFloat()
                val outR = bodyLpR.toFloat()
                left[i] = outL
                right[i] = outR
                if (outL != 0f || outR != 0f) anyAudible = true
            }
        }
        return anyAudible
    }

    /**
     * Convenience mono 16-bit PCM render method kept for backward compatibility with JVM tests.
     */
    fun render(out: ShortArray): Boolean {
        val left = FloatArray(out.size)
        val right = FloatArray(out.size)
        val active = renderStereo(left, right)
        for (i in out.indices) {
            val mixed = tanh(((left[i] + right[i]) * 0.7071).toDouble() * 0.94)
            out[i] = (mixed * Short.MAX_VALUE).toInt()
                .coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
                .toShort()
        }
        return active
    }

    private fun releaseEnvelopeAt(
        v: Voice,
        attackSamples: Double = (sampleRate * 0.0028).coerceAtLeast(1.0),
        releaseTotalSamples: Double = (sampleRate * 0.16).coerceAtLeast(1.0),
    ): Double {
        val attack = (v.ageSamples / attackSamples).coerceIn(0.0, 1.0)
        val fundamental = v.partialEnvs[0]
        return if (v.releasing) {
            v.releaseStartEnv * exp(-4.8 * (v.releaseSamples / releaseTotalSamples))
        } else {
            attack * fundamental
        }
    }

    companion object {
        fun midiToHz(pitch: Int): Double = 440.0 * 2.0.pow((pitch - 69) / 12.0)
    }
}

/**
 * Android stereo [AudioTrack] host wrapping a swappable [PianoSynthEngine] and [StereoAudioEffect].
 * Call [start] before triggering notes and [release] when the owning screen/sheet disposes.
 */
class SimplePianoSynth(
    private val context: Context? = null,
    sampleRate: Int = 44100,
    initialVoice: PianoVoice = PianoVoice.MDA_PIANO,
    initialEngine: PianoSynthEngine? = null,
    initialEffect: StereoAudioEffect = FreeverbEffect(sampleRate = sampleRate),
) {
    private val sr = sampleRate

    @Volatile
    private var currentVoice: PianoVoice = initialVoice

    @Volatile
    private var engine: PianoSynthEngine = initialEngine ?: buildEngineForVoice(initialVoice)

    @Volatile
    private var effect: StereoAudioEffect = initialEffect

    var voice: PianoVoice
        get() = currentVoice
        set(value) {
            if (value == currentVoice && engine.id == expectedEngineId(value)) return
            currentVoice = value
            val current = engine
            if (current is PianoSynthCore && (value == PianoVoice.GRAND || value == PianoVoice.FELT)) {
                current.voice = value
            } else {
                setEngine(buildEngineForVoice(value))
            }
        }

    @Volatile
    private var reverbOn: Boolean = initialEffect !is BypassEffect

    var reverbEnabled: Boolean
        get() = reverbOn
        set(value) {
            if (value == reverbOn) return
            reverbOn = value
            setEffect(if (value) FreeverbEffect(sampleRate = sr) else BypassEffect())
        }

    private fun expectedEngineId(v: PianoVoice): String = when (v) {
        PianoVoice.MDA_PIANO -> "mda_concert"
        PianoVoice.PF_SALAMANDER -> "pf_salamander"
        PianoVoice.GRAND -> "additive_grand"
        PianoVoice.FELT -> "additive_felt"
        PianoVoice.ORGAN_PIPE -> "organ_pipe"
        PianoVoice.ORGAN_TONEWHEEL -> "organ_tonewheel"
    }

    private fun buildEngineForVoice(v: PianoVoice): PianoSynthEngine = when (v) {
        PianoVoice.MDA_PIANO -> {
            val waves = loadMdaWaves(context)
            if (waves != null) MdaPianoEngine(waves = waves, sampleRate = sr)
            else PianoSynthCore(sampleRate = sr, voice = PianoVoice.GRAND)
        }
        PianoVoice.PF_SALAMANDER -> {
            val patch = loadPfSalamanderPatch(context)
            if (patch != null) PfPartialEngine(patch = patch, sampleRate = sr)
            else PianoSynthCore(sampleRate = sr, voice = PianoVoice.GRAND)
        }
        PianoVoice.GRAND -> PianoSynthCore(sampleRate = sr, voice = PianoVoice.GRAND)
        PianoVoice.FELT -> PianoSynthCore(sampleRate = sr, voice = PianoVoice.FELT)
        PianoVoice.ORGAN_PIPE -> OrganEngine(sampleRate = sr, mode = OrganEngine.Mode.PIPE)
        PianoVoice.ORGAN_TONEWHEEL -> OrganEngine(sampleRate = sr, mode = OrganEngine.Mode.TONEWHEEL)
    }

    fun setEngine(next: PianoSynthEngine) {
        engine.clear()
        effect.reset()
        engine = next
    }

    fun setEffect(next: StereoAudioEffect) {
        effect.reset()
        effect = next
    }

    private val running = AtomicBoolean(false)
    private var worker: Thread? = null
    private var audioTrack: AudioTrack? = null

    fun start() {
        if (!running.compareAndSet(false, true)) return
        val sr = engine.sampleRate
        val minBuf = AudioTrack.getMinBufferSize(
            sr,
            AudioFormat.CHANNEL_OUT_STEREO,
            AudioFormat.ENCODING_PCM_16BIT,
        ).coerceAtLeast(4096)

        val track = runCatching {
            AudioTrack.Builder()
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                        .build(),
                )
                .setAudioFormat(
                    AudioFormat.Builder()
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setSampleRate(sr)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_STEREO)
                        .build(),
                )
                .setBufferSizeInBytes(minBuf * 2)
                .setTransferMode(AudioTrack.MODE_STREAM)
                .build()
        }.getOrNull()

        if (track == null || track.state != AudioTrack.STATE_INITIALIZED) {
            track?.release()
            running.set(false)
            return
        }

        audioTrack = track
        track.play()
        val frames = 512
        val left = FloatArray(frames)
        val right = FloatArray(frames)
        val interleaved = ShortArray(frames * 2)
        var tailBlocks = 0

        worker = Thread({
            try {
                while (running.get()) {
                    val active = engine.renderStereo(left, right)
                    if (active) {
                        tailBlocks = (sr * 1.4f / frames).toInt().coerceAtLeast(16)
                    }
                    if (active || tailBlocks > 0) {
                        if (!active) tailBlocks--
                        effect.process(left, right, frames)
                        for (i in 0 until frames) {
                            val l = tanh(left[i].toDouble() * 0.94)
                            val r = tanh(right[i].toDouble() * 0.94)
                            interleaved[i * 2] = (l * Short.MAX_VALUE).toInt()
                                .coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
                                .toShort()
                            interleaved[i * 2 + 1] = (r * Short.MAX_VALUE).toInt()
                                .coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
                                .toShort()
                        }
                        track.write(interleaved, 0, interleaved.size)
                    } else {
                        Thread.sleep(10L)
                    }
                }
            } catch (_: InterruptedException) {
                // Clean shutdown
            } finally {
                runCatching {
                    track.pause()
                    track.flush()
                    track.stop()
                    track.release()
                }
            }
        }, "SimplePianoSynth").apply {
            isDaemon = true
            start()
        }
    }

    fun noteOn(pitch: Int, velocity: Int = 88) {
        if (!running.get()) start()
        engine.noteOn(pitch, velocity)
    }

    fun noteOff(pitch: Int) {
        engine.noteOff(pitch)
    }

    fun setSustainPedal(down: Boolean) {
        engine.setSustainPedal(down)
    }

    fun allNotesOff() {
        engine.allNotesOff()
    }

    /**
     * Plays a brief C-major arpeggiated chord on the currently active voice so the user
     * can audition voices directly from the voice picker modal.
     */
    fun playAuditionChord() {
        if (!running.get()) start()
        Thread({
            val notes = intArrayOf(48, 60, 64, 67, 72)
            engine.allNotesOff()
            for (n in notes) {
                engine.noteOn(n, 94)
                runCatching { Thread.sleep(55L) }
            }
            runCatching { Thread.sleep(650L) }
            for (n in notes) {
                engine.noteOff(n)
            }
        }, "VoiceAudition").apply {
            isDaemon = true
            start()
        }
    }

    /**
     * Plays a short crisp woodblock metronome click (~18ms) on a background AudioTrack write.
     */
    fun playClick(accent: Boolean = false) {
        Thread({
            val sr = 44100
            val len = (sr * 0.022).toInt()
            val freq = if (accent) 1280.0 else 920.0
            val pcm = ShortArray(len) { i ->
                val env = exp(-i / (sr * 0.005))
                val sample = sin(2.0 * PI * freq * i / sr) * env * if (accent) 0.52 else 0.34
                (sample * Short.MAX_VALUE).toInt().toShort()
            }
            val track = runCatching {
                AudioTrack.Builder()
                    .setAudioAttributes(
                        AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_MEDIA)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                            .build(),
                    )
                    .setAudioFormat(
                        AudioFormat.Builder()
                            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                            .setSampleRate(sr)
                            .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                            .build(),
                    )
                    .setBufferSizeInBytes(pcm.size * 2)
                    .setTransferMode(AudioTrack.MODE_STATIC)
                    .build()
            }.getOrNull() ?: return@Thread
            runCatching {
                track.write(pcm, 0, pcm.size)
                track.play()
                Thread.sleep(32L)
                track.stop()
            }
            runCatching { track.release() }
        }, "MetronomeClick").apply {
            isDaemon = true
            start()
        }
    }

    fun release() {
        if (!running.compareAndSet(true, false)) {
            engine.clear()
            effect.reset()
            return
        }
        engine.clear()
        effect.reset()
        worker?.interrupt()
        worker = null
        audioTrack = null
    }

    private companion object {
        @Volatile
        private var cachedMdaWaves: ShortArray? = null

        @Volatile
        private var cachedPfPatch: PfPartialEngine.Patch? = null

        private fun loadMdaWaves(context: Context?): ShortArray? {
            cachedMdaWaves?.let { return it }
            val appCtx = context?.applicationContext ?: return null
            return synchronized(this) {
                cachedMdaWaves ?: runCatching {
                    appCtx.assets.open(MdaPianoEngine.ASSET_PATH).use { it.readBytes() }
                }.mapCatching { MdaPianoEngine.decodePcmBytes(it) }.getOrNull()?.also {
                    cachedMdaWaves = it
                }
            }
        }

        private fun loadPfSalamanderPatch(context: Context?): PfPartialEngine.Patch? {
            cachedPfPatch?.let { return it }
            val appCtx = context?.applicationContext ?: return null
            return synchronized(this) {
                cachedPfPatch ?: runCatching {
                    appCtx.assets.open(PfPartialEngine.ASSET_PATH).use { it.readBytes() }
                }.mapCatching { PfPartialEngine.decodePatchBytes(it) }.getOrNull()?.also {
                    cachedPfPatch = it
                }
            }
        }
    }
}
