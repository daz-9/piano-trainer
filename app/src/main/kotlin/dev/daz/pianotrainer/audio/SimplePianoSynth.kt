package dev.daz.pianotrainer.audio

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.pow
import kotlin.math.sin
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
        val freqHz: Double,
        val velocityGain: Double,
        val decayRate: Double,
        var phase: Double = 0.0,
        var ageSamples: Long = 0L,
        var releasing: Boolean = false,
        var releaseSamples: Long = 0L,
        var releaseStartEnv: Double = 1.0,
    ) {
        val phaseInc: Double = (2.0 * PI * freqHz) / 44100.0
    }

    private val lock = Any()
    private val voices = ArrayList<Voice>(maxVoices)

    fun activeVoiceCount(): Int = synchronized(lock) { voices.size }

    fun noteOn(pitch: Int, velocity: Int = 88) {
        val clampedPitch = pitch.coerceIn(21, 108)
        val velNorm = (velocity.coerceIn(1, 127) / 127.0).pow(1.35)
        val freqHz = midiToHz(clampedPitch)
        // High notes decay faster, bass notes ring warmer and longer (natural piano curve).
        val baseDecay = if (voice == PianoVoice.GRAND) 3.6 else 2.8
        val decaySeconds = (baseDecay * (0.54).pow((clampedPitch - 21) / 48.0)).coerceIn(0.45, 4.2)
        val decayRate = 4.5 / (decaySeconds * sampleRate)

        synchronized(lock) {
            // Re-trigger same pitch cleanly if already active.
            voices.removeAll { it.pitch == clampedPitch }
            if (voices.size >= maxVoices) {
                // Steal the oldest releasing voice first, otherwise oldest active voice.
                val victimIdx = voices.indices.minWithOrNull(
                    compareBy<Int> { if (voices[it].releasing) 0 else 1 }
                        .thenByDescending { voices[it].ageSamples },
                ) ?: 0
                voices.removeAt(victimIdx)
            }
            voices.add(
                Voice(
                    pitch = clampedPitch,
                    freqHz = freqHz,
                    velocityGain = velNorm * 0.42,
                    decayRate = decayRate,
                ),
            )
        }
    }

    fun noteOff(pitch: Int) {
        synchronized(lock) {
            for (v in voices) {
                if (v.pitch == pitch && !v.releasing) {
                    v.releasing = true
                    v.releaseStartEnv = envelopeAt(v)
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
                    v.releaseStartEnv = envelopeAt(v)
                    v.releaseSamples = 0L
                }
            }
        }
    }

    fun clear() {
        synchronized(lock) {
            voices.clear()
        }
    }

    /**
     * Renders [out.size] mono 16-bit PCM samples into [out].
     * Returns true if any voice was audible during this buffer.
     */
    fun render(out: ShortArray): Boolean {
        val srRatio = 44100.0 / sampleRate.toDouble()
        val attackSamples = (sampleRate * 0.004).coerceAtLeast(1.0)
        val releaseTotalSamples = (sampleRate * 0.14).coerceAtLeast(1.0)
        var anyAudible = false

        synchronized(lock) {
            for (i in out.indices) {
                if (voices.isEmpty()) {
                    out[i] = 0
                    continue
                }
                var sum = 0.0
                var idx = 0
                while (idx < voices.size) {
                    val v = voices[idx]
                    val env = envelopeAt(v, attackSamples, releaseTotalSamples)
                    if (env <= 0.0005 && (v.releasing || v.ageSamples > sampleRate / 10)) {
                        voices.removeAt(idx)
                        continue
                    }

                    val p = v.phase
                    val currentVoice = voice
                    var s = if (currentVoice == PianoVoice.GRAND) {
                        // Brighter concert-grand-inspired timbre: richer upper partials + subtle unison string detune.
                        val hDecay = exp(-v.ageSamples * v.decayRate * 1.12)
                        val hDecayFast = exp(-v.ageSamples * v.decayRate * 2.15)
                        val detune = 0.0016 * v.phase
                        var g = (sin(p) * 0.56 + sin(p + detune) * 0.44)
                        g += sin(p * 2.0) * (0.48 * hDecay)
                        g += sin(p * 3.0) * (0.28 * hDecay * hDecay)
                        g += sin(p * 4.0) * (0.16 * hDecayFast)
                        g += sin(p * 5.0) * (0.09 * hDecayFast)
                        g += sin(p * 6.0) * (0.05 * hDecayFast)
                        // Crisper felt-hammer strike transient on the first ~14ms.
                        if (v.ageSamples < sampleRate / 70) {
                            val tDecay = exp(-v.ageSamples / (sampleRate * 0.0032))
                            g += sin(p * 7.0) * 0.20 * tDecay
                        }
                        g * 0.86
                    } else {
                        // Warm felt/electric-piano additive blend (harmonics fade faster than fundamental).
                        val hDecay = exp(-v.ageSamples * v.decayRate * 1.45)
                        var f = sin(p) * 1.00
                        f += sin(p * 2.0) * (0.34 * hDecay)
                        f += sin(p * 3.0) * (0.14 * hDecay * hDecay)
                        f += sin(p * 4.0) * (0.05 * hDecay * hDecay)
                        // Subtle soft hammer transient on the first ~10ms.
                        if (v.ageSamples < sampleRate / 90) {
                            val tDecay = exp(-v.ageSamples / (sampleRate * 0.0025))
                            f += sin(p * 5.0) * 0.12 * tDecay
                        }
                        f
                    }

                    sum += s * env * v.velocityGain
                    v.phase = p + (v.phaseInc * srRatio)
                    if (v.phase >= 2.0 * PI) v.phase -= 2.0 * PI
                    v.ageSamples++
                    if (v.releasing) v.releaseSamples++
                    idx++
                }

                // Gentle soft-clipping limiter so dense chords stay warm and never harshly clip.
                val limited = tanh(sum * 0.92)
                out[i] = (limited * Short.MAX_VALUE).toInt().coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()
                if (limited != 0.0) anyAudible = true
            }
        }
        return anyAudible
    }

    private fun envelopeAt(
        v: Voice,
        attackSamples: Double = (sampleRate * 0.004).coerceAtLeast(1.0),
        releaseTotalSamples: Double = (sampleRate * 0.14).coerceAtLeast(1.0),
    ): Double {
        val attack = (v.ageSamples / attackSamples).coerceIn(0.0, 1.0)
        val sustain = exp(-v.ageSamples * v.decayRate)
        return if (v.releasing) {
            v.releaseStartEnv * exp(-4.8 * (v.releaseSamples / releaseTotalSamples))
        } else {
            attack * sustain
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
