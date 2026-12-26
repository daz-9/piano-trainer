package dev.daz.pianotrainer.audio

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.tanh

/**
 * Pure-Kotlin polyphonic organ synthesis engine implementing [PianoSynthEngine] with zero
 * sample dependencies:
 *  - [Mode.PIPE]: Cathedral Principal chorus (16', 8', 4', 2⅔', 2', 1⅓') with subtle rank
 *    detuning, breathy wind-chiff onset, pipe-speech attack/release, and alternating C/C#
 *    facade stereo spread.
 *  - [Mode.TONEWHEEL]: Classic 9-drawbar Hammond B3 tonewheel organ (16', 5⅓', 8', 4', 2⅔',
 *    2', 1⅗', 1⅓', 1') with top/bottom foldback, key-click transient, 3rd-harmonic percussion,
 *    mild tube drive, and stereo rotary Leslie modulation.
 */
class OrganEngine(
    override val sampleRate: Int = 44100,
    val mode: Mode = Mode.PIPE,
    private val maxVoices: Int = 24,
) : PianoSynthEngine {

    enum class Mode {
        PIPE,
        TONEWHEEL,
    }

    override val id: String = if (mode == Mode.PIPE) "organ_pipe" else "organ_tonewheel"
    override val displayName: String = if (mode == Mode.PIPE) "Pipe Organ" else "Tonewheel B3"

    private class Voice(
        val pitch: Int,
        val gain: Double,
        val panL: Double,
        val panR: Double,
        val rankCount: Int,
        val phases: DoubleArray,
        val phaseIncs: DoubleArray,
        val detunePhases: DoubleArray,
        val detuneIncs: DoubleArray,
        val rankAmps: DoubleArray,
        var chiffEnv: Double,
        val chiffDecayMult: Double,
        val chiffLpCoeff: Double,
        var chiffLpState: Double = 0.0,
        var percPhase: Double = 0.0,
        val percInc: Double = 0.0,
        var percEnv: Double = 0.0,
        val percDecayMult: Double = 1.0,
        var noiseSeed: Int,
        var env: Double = 0.0,
        var keyHeld: Boolean = true,
        var releasing: Boolean = false,
        var ageSamples: Long = 0L,
    )

    private val lock = Any()
    private val voices = ArrayList<Voice>(maxVoices)
    private var sustainDown = false
    private val sr = sampleRate.toDouble()
    private var rotaryPhase = 0.0
    private val rotaryInc = (2.0 * PI * 5.6) / sr // ~5.6 Hz warm Leslie chorus/tremolo

    fun activeVoiceCount(): Int = synchronized(lock) { voices.size }

    override fun noteOn(pitch: Int, velocity: Int) {
        val clampedPitch = pitch.coerceIn(21, 108)
        val clampedVel = velocity.coerceIn(1, 127)
        // Organs are much less velocity-sensitive than pianos, but a gentle touch nuance feels musical.
        val velScale = 0.72 + 0.28 * (clampedVel / 127.0)
        val baseHz = 440.0 * 2.0.pow((clampedPitch - 69) / 12.0)
        val nyquist = sr * 0.44
        val twoPi = 2.0 * PI

        val multipliers: DoubleArray
        val weights: DoubleArray
        val detuneCents: Double
        val panL: Double
        val panR: Double
        val chiffLevel: Double
        val chiffDecaySec: Double
        val chiffCutoffHz: Double
        var percInc = 0.0
        var percEnv = 0.0
        var percDecayMult = 1.0

        if (mode == Mode.PIPE) {
            // Cathedral Principal Chorus: 16' (subtle), 8', 4', 2⅔', 2', 1⅓', 1'
            multipliers = doubleArrayOf(0.5, 1.0, 2.0, 3.0, 4.0, 6.0, 8.0)
            val bassWeight = if (clampedPitch < 54) 0.46 else 0.24
            weights = doubleArrayOf(bassWeight, 1.00, 0.76, 0.34, 0.52, 0.24, 0.16)
            detuneCents = 2.2 // Subtle chorus shimmer between ranks
            // Alternating C / C# chest panning like a real cathedral facade
            val side = if ((clampedPitch and 1) == 0) -0.42 else 0.42
            val angle = (side + 1.0) * (PI / 4.0)
            panL = cos(angle)
            panR = sin(angle)
            chiffLevel = 0.20
            chiffDecaySec = 0.028
            chiffCutoffHz = (baseHz * 3.5).coerceIn(900.0, 4200.0)
        } else {
            // Hammond B3 9-drawbar tonewheel: 16', 5⅓', 8', 4', 2⅔', 2', 1⅗', 1⅓', 1'
            // Classic jazz/gospel registration: 888430200
            multipliers = doubleArrayOf(0.5, 1.5, 1.0, 2.0, 3.0, 4.0, 5.0, 6.0, 8.0)
            weights = doubleArrayOf(0.95, 0.78, 1.00, 0.52, 0.36, 0.18, 0.22, 0.12, 0.14)
            detuneCents = 0.4
            panL = 0.7071
            panR = 0.7071
            // Crisp 9-contact key-click transient
            chiffLevel = 0.28
            chiffDecaySec = 0.0026
            chiffCutoffHz = 3600.0
            // 3rd-harmonic Hammond percussion (fast decay)
            val percHz = foldbackHz(baseHz * 3.0)
            if (percHz < nyquist) {
                percInc = twoPi * percHz / sr
                percEnv = 0.42
                percDecayMult = exp(-1.0 / (sr * 0.085))
            }
        }

        val rankCount = multipliers.size
        val phases = DoubleArray(rankCount)
        val phaseIncs = DoubleArray(rankCount)
        val detunePhases = DoubleArray(rankCount)
        val detuneIncs = DoubleArray(rankCount)
        val rankAmps = DoubleArray(rankCount)
        val detuneRatio = 2.0.pow(detuneCents / 1200.0)

        for (k in 0 until rankCount) {
            val rawHz = baseHz * multipliers[k]
            val freq = if (mode == Mode.TONEWHEEL) foldbackHz(rawHz) else rawHz
            if (freq < 26.0 || freq > nyquist) {
                rankAmps[k] = 0.0
            } else {
                phaseIncs[k] = twoPi * freq / sr
                detuneIncs[k] = twoPi * (freq * detuneRatio) / sr
                // Randomize initial rank phase slightly so chords sound organic, not phase-locked
                val startPhase = ((clampedPitch * 37 + k * 97) % 360) * (PI / 180.0)
                phases[k] = startPhase
                detunePhases[k] = startPhase * 0.5
                rankAmps[k] = weights[k]
            }
        }

        val chiffDecayMult = exp(-1.0 / (sr * chiffDecaySec))
        val chiffLpCoeff = (1.0 - exp(-twoPi * chiffCutoffHz / sr)).coerceIn(0.02, 0.9)

        val voice = Voice(
            pitch = clampedPitch,
            gain = velScale * (if (mode == Mode.PIPE) 0.14 else 0.13),
            panL = panL,
            panR = panR,
            rankCount = rankCount,
            phases = phases,
            phaseIncs = phaseIncs,
            detunePhases = detunePhases,
            detuneIncs = detuneIncs,
            rankAmps = rankAmps,
            chiffEnv = chiffLevel,
            chiffDecayMult = chiffDecayMult,
            chiffLpCoeff = chiffLpCoeff,
            percInc = percInc,
            percEnv = percEnv,
            percDecayMult = percDecayMult,
            noiseSeed = (clampedPitch * 13397 + clampedVel * 65537) xor 0x3C79A1,
        )

        synchronized(lock) {
            voices.removeAll { it.pitch == clampedPitch }
            if (voices.size >= maxVoices) {
                val victimIdx = voices.indices.minWithOrNull(
                    compareBy<Int> { if (voices[it].releasing) 0 else 1 }
                        .thenByDescending { voices[it].ageSamples },
                ) ?: 0
                voices.removeAt(victimIdx)
            }
            voices.add(voice)
        }
    }

    override fun noteOff(pitch: Int) {
        synchronized(lock) {
            for (v in voices) {
                if (v.pitch == pitch) {
                    v.keyHeld = false
                    if (!sustainDown) v.releasing = true
                }
            }
        }
    }

    override fun setSustainPedal(down: Boolean) {
        synchronized(lock) {
            sustainDown = down
            if (!down) {
                for (v in voices) {
                    if (!v.keyHeld) v.releasing = true
                }
            }
        }
    }

    override fun allNotesOff() {
        synchronized(lock) {
            sustainDown = false
            for (v in voices) {
                v.keyHeld = false
                v.releasing = true
            }
        }
    }

    override fun clear() {
        synchronized(lock) {
            voices.clear()
            sustainDown = false
        }
    }

    override fun renderStereo(left: FloatArray, right: FloatArray): Boolean {
        val frames = minOf(left.size, right.size)
        val twoPi = 2.0 * PI
        val attackStep = 1.0 / (sr * (if (mode == Mode.PIPE) 0.022 else 0.0035)).coerceAtLeast(1.0)
        val releaseMult = exp(-5.0 / (sr * (if (mode == Mode.PIPE) 0.14 else 0.035)).coerceAtLeast(1.0))
        var anyAudible = false

        synchronized(lock) {
            if (voices.isEmpty()) {
                left.fill(0f, 0, frames)
                right.fill(0f, 0, frames)
                return false
            }

            for (i in 0 until frames) {
                var sumL = 0.0
                var sumR = 0.0
                var idx = 0
                while (idx < voices.size) {
                    val v = voices[idx]
                    if (v.releasing) {
                        v.env *= releaseMult
                        if (v.env <= 0.0005) {
                            voices.removeAt(idx)
                            continue
                        }
                    } else if (v.env < 1.0) {
                        v.env = (v.env + attackStep).coerceAtMost(1.0)
                    }

                    var sample = 0.0
                    for (k in 0 until v.rankCount) {
                        val amp = v.rankAmps[k]
                        if (amp <= 0.0) continue
                        val p = v.phases[k]
                        var nextP = p + v.phaseIncs[k]
                        if (nextP >= twoPi) nextP -= twoPi
                        v.phases[k] = nextP

                        if (mode == Mode.PIPE) {
                            val dp = v.detunePhases[k]
                            var nextDp = dp + v.detuneIncs[k]
                            if (nextDp >= twoPi) nextDp -= twoPi
                            v.detunePhases[k] = nextDp
                            sample += (sin(p) * 0.68 + sin(dp) * 0.32) * amp
                        } else {
                            sample += sin(p) * amp
                        }
                    }

                    if (v.percEnv > 0.001) {
                        sample += sin(v.percPhase) * v.percEnv
                        var np = v.percPhase + v.percInc
                        if (np >= twoPi) np -= twoPi
                        v.percPhase = np
                        v.percEnv *= v.percDecayMult
                    }

                    if (v.chiffEnv > 0.001) {
                        var seed = v.noiseSeed
                        seed = seed * 1664525 + 1013904223
                        v.noiseSeed = seed
                        val white = ((seed shr 16) and 0x7FFF) / 16384.0 - 1.0
                        v.chiffLpState += v.chiffLpCoeff * (white - v.chiffLpState)
                        sample += v.chiffLpState * v.chiffEnv
                        v.chiffEnv *= v.chiffDecayMult
                    }

                    val out = sample * v.env * v.gain
                    sumL += out * v.panL
                    sumR += out * v.panR
                    v.ageSamples++
                    idx++
                }

                if (mode == Mode.TONEWHEEL) {
                    // Warm tube saturation + stereo rotary Leslie AM/panning
                    val driven = tanh((sumL + sumR) * 0.82)
                    val lfo = sin(rotaryPhase)
                    val lfoQ = cos(rotaryPhase)
                    rotaryPhase += rotaryInc
                    if (rotaryPhase >= twoPi) rotaryPhase -= twoPi
                    val outL = (driven * (0.82 + 0.18 * lfo)).toFloat()
                    val outR = (driven * (0.82 + 0.18 * lfoQ)).toFloat()
                    left[i] = outL
                    right[i] = outR
                    if (outL != 0f || outR != 0f) anyAudible = true
                } else {
                    val outL = sumL.toFloat()
                    val outR = sumR.toFloat()
                    left[i] = outL
                    right[i] = outR
                    if (outL != 0f || outR != 0f) anyAudible = true
                }
            }
        }
        return anyAudible
    }

    private companion object {
        // Real Hammond tonewheel generator spans ~32.7 Hz (C1) to ~5920 Hz (F#8);
        // upper drawbars fold back an octave when exceeding the top tonewheel.
        fun foldbackHz(hz: Double): Double {
            var f = hz
            while (f > 5920.0) f *= 0.5
            while (f > 0.0 && f < 32.7) f *= 2.0
            return f
        }
    }
}
