package dev.daz.pianotrainer.audio

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tanh

/**
 * Selectable synthesis timbre for the built-in offline piano player.
 */
enum class PianoVoice {
    FELT,
    GRAND,
}

/**
 * Pure-Kotlin polyphonic piano synthesis core (no Android dependencies),
 * decoupled from AudioTrack so it can be unit-tested directly on the JVM.
 *
 * Models acoustic piano timbre via:
 *  - Stiff-string inharmonicity: f_k = k * f_0 * sqrt(1 + B * k^2)
 *  - Per-partial exponential decay (upper partials fade progressively faster than the fundamental)
 *  - Continuous unison string detuning (separate phase accumulator — no wrap buzz)
 *  - Velocity-mapped spectral brightness + filtered wooden hammer-strike transient
 */
class PianoSynthCore(
    val sampleRate: Int = 44100,
    val maxVoices: Int = 24,
    voice: PianoVoice = PianoVoice.GRAND,
) {
    @Volatile
    var voice: PianoVoice = voice

    private class Voice(
        val pitch: Int,
        val velocityGain: Double,
        val isGrand: Boolean,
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
        var releasing: Boolean = false,
        var releaseSamples: Long = 0L,
        var releaseStartEnv: Double = 1.0,
    )

    private val lock = Any()
    private val voices = ArrayList<Voice>(maxVoices)
    private var bodyLpState: Double = 0.0

    fun activeVoiceCount(): Int = synchronized(lock) { voices.size }

    fun noteOn(pitch: Int, velocity: Int = 88) {
        val clampedPitch = pitch.coerceIn(21, 108)
        val clampedVel = velocity.coerceIn(1, 127)
        val velRatio = clampedVel / 127.0
        val velNorm = velRatio.pow(1.35)
        val brightness = velRatio.pow(0.85)
        val freqHz = midiToHz(clampedPitch)
        val isGrand = voice == PianoVoice.GRAND

        // Natural piano decay: bass strings ring long, treble strings decay quickly.
        val baseDecay = if (isGrand) 4.2 else 3.1
        val decaySeconds = (baseDecay * (0.52).pow((clampedPitch - 21) / 48.0)).coerceIn(0.45, 5.0)
        val baseDecayRate = 4.6 / (decaySeconds * sampleRate)

        // Piano string stiffness (inharmonicity coefficient B increases with pitch).
        val pitchFrac = (clampedPitch - 21) / 87.0
        val inharmonicityB = (0.00012 + 0.00048 * pitchFrac * pitchFrac) * (if (isGrand) 1.0 else 0.7)

        val partialCount = if (isGrand) 7 else 5
        val baseWeights = if (isGrand) {
            doubleArrayOf(1.00, 0.52, 0.32, 0.20, 0.12, 0.075, 0.045)
        } else {
            doubleArrayOf(1.00, 0.34, 0.15, 0.065, 0.028)
        }
        val decaySpeedMultipliers = if (isGrand) {
            doubleArrayOf(1.00, 1.38, 1.95, 2.75, 3.80, 5.10, 6.80)
        } else {
            doubleArrayOf(1.00, 1.65, 2.50, 3.60, 5.00)
        }

        val phases = DoubleArray(partialCount)
        val phaseIncs = DoubleArray(partialCount)
        val partialAmps = DoubleArray(partialCount)
        val partialEnvs = DoubleArray(partialCount) { 1.0 }
        val partialDecayMults = DoubleArray(partialCount)
        val nyquistLimit = sampleRate * 0.44

        for (k in 0 until partialCount) {
            val harmonic = k + 1
            val stretchedHz = harmonic * freqHz * sqrt(1.0 + inharmonicityB * harmonic * harmonic)
            phaseIncs[k] = (2.0 * PI * stretchedHz) / sampleRate.toDouble()
            // Velocity shapes upper harmonics: soft hits stay warm, loud hits shine.
            val velTilt = if (k == 0) 1.0 else (0.35 + 0.65 * brightness).pow(k * 0.55)
            // Roll off high partials gently in the upper register so treble isn't shrill.
            val regRoll = if (k == 0) 1.0 else (1.0 - 0.45 * pitchFrac).coerceIn(0.45, 1.0)
            partialAmps[k] = if (stretchedHz < nyquistLimit) {
                baseWeights[k] * velTilt * regRoll
            } else {
                0.0
            }
            partialDecayMults[k] = exp(-baseDecayRate * decaySpeedMultipliers[k])
        }

        // Unison string detune: subtle acoustic chorus beating (~1.5 cents in Grand, ~0.8 cents in Felt).
        val detuneFactor = if (isGrand) 1.0009 else 1.00045
        val unisonInc = (2.0 * PI * freqHz * detuneFactor) / sampleRate.toDouble()

        // Filtered hammer-strike transient (short percussive wooden/felt thump on onset).
        val hammerDecaySec = if (isGrand) 0.0042 else 0.0055
        val hammerDecayMult = exp(-1.0 / (sampleRate * hammerDecaySec))
        val hammerCutoffHz = if (isGrand) 1900.0 + 1200.0 * brightness else 850.0 + 450.0 * brightness
        val hammerLpCoeff = (1.0 - exp(-2.0 * PI * hammerCutoffHz / sampleRate)).coerceIn(0.02, 0.85)
        val hammerLevel = (if (isGrand) 0.24 else 0.14) * (0.4 + 0.6 * brightness)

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
                    velocityGain = velNorm * (if (isGrand) 0.38 else 0.44),
                    isGrand = isGrand,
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

    fun noteOff(pitch: Int) {
        synchronized(lock) {
            for (v in voices) {
                if (v.pitch == pitch && !v.releasing) {
                    v.releasing = true
                    v.releaseStartEnv = releaseEnvelopeAt(v)
                    v.releaseSamples = 0L
                }
            }
        }
    }

    fun allNotesOff() {
        synchronized(lock) {
            for (v in voices) {
                if (!v.releasing) {
                    v.releasing = true
                    v.releaseStartEnv = releaseEnvelopeAt(v)
                    v.releaseSamples = 0L
                }
            }
        }
    }

    fun clear() {
        synchronized(lock) {
            voices.clear()
            bodyLpState = 0.0
        }
    }

    /**
     * Renders [out.size] mono 16-bit PCM samples into [out].
     * Returns true if any voice was audible during this buffer.
     */
    fun render(out: ShortArray): Boolean {
        val attackSamples = (sampleRate * 0.0028).coerceAtLeast(1.0)
        val releaseTotalSamples = (sampleRate * 0.16).coerceAtLeast(1.0)
        val twoPi = 2.0 * PI
        // Gentle soundboard warmth low-pass (~7.5 kHz) on the master bus.
        val bodyLpCoeff = (1.0 - exp(-twoPi * 7500.0 / sampleRate)).coerceIn(0.1, 0.95)
        var anyAudible = false

        synchronized(lock) {
            for (i in out.indices) {
                if (voices.isEmpty()) {
                    bodyLpState *= 0.995
                    out[i] = 0
                    continue
                }
                var sum = 0.0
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
                    sum += sample * gateEnv.coerceIn(0.0, 1.0) * v.velocityGain

                    v.ageSamples++
                    if (v.releasing) v.releaseSamples++
                    idx++
                }

                bodyLpState += bodyLpCoeff * (sum - bodyLpState)
                val limited = tanh(bodyLpState * 0.94)
                out[i] = (limited * Short.MAX_VALUE).toInt()
                    .coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
                    .toShort()
                if (limited != 0.0) anyAudible = true
            }
        }
        return anyAudible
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
 * Android AudioTrack host wrapping [PianoSynthCore].
 * Call [start] before triggering notes and [release] when the owning screen/sheet disposes.
 */
class SimplePianoSynth(
    sampleRate: Int = 44100,
    initialVoice: PianoVoice = PianoVoice.GRAND,
) {
    private val core = PianoSynthCore(sampleRate = sampleRate, voice = initialVoice)

    var voice: PianoVoice
        get() = core.voice
        set(value) {
            core.voice = value
        }
    private val running = AtomicBoolean(false)
    private var worker: Thread? = null
    private var audioTrack: AudioTrack? = null

    fun start() {
        if (!running.compareAndSet(false, true)) return
        val minBuf = AudioTrack.getMinBufferSize(
            core.sampleRate,
            AudioFormat.CHANNEL_OUT_MONO,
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
                        .setSampleRate(core.sampleRate)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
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
        val buf = ShortArray(512)
        worker = Thread({
            try {
                while (running.get()) {
                    val active = core.render(buf)
                    if (active) {
                        track.write(buf, 0, buf.size)
                    } else {
                        // Write brief silence to avoid stalling, then sleep lightly when idle.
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
        core.noteOn(pitch, velocity)
    }

    fun noteOff(pitch: Int) {
        core.noteOff(pitch)
    }

    fun allNotesOff() {
        core.allNotesOff()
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
            core.clear()
            return
        }
        core.clear()
        worker?.interrupt()
        worker = null
        audioTrack = null
    }
}
