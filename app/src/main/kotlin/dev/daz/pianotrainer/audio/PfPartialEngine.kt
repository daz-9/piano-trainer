package dev.daz.pianotrainer.audio

import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Pure-Kotlin port of pfsynth's parametric partial piano model (`pf_partial.c`, MIT License:
 * Copyright (c) 2026 John O'Laughlin, https://github.com/olaugh/pfsynth) using the fitted
 * Salamander Grand patch (`assets/synth/pf_salamander.bin`, 42 KB, zero PCM samples).
 *
 * Uses incremental complex oscillator rotations + piecewise-exponential 10-point partial
 * envelopes, register-dependent raised-cosine onsets, unison beating, damper pedal physics,
 * and constant-power stereo panning across the keyboard.
 */
class PfPartialEngine(
    private val patch: Patch,
    override val sampleRate: Int = 44100,
    private val maxVoices: Int = 20,
    private val maxModes: Int = 36,
) : PianoSynthEngine {
    override val id: String = "pf_salamander"
    override val displayName: String = "Salamander"

    class Patch(
        val tuningRatio: FloatArray, // [ANCHORS]
        val tuningB: FloatArray, // [ANCHORS]
        val envelope: ByteArray, // [ANCHORS * LAYERS * MODES * POINTS] unsigned 0..255
        val phase: ByteArray, // [ANCHORS * LAYERS * MODES] unsigned 0..255
    ) {
        fun envAt(anchor: Int, layer: Int, mode: Int, point: Int): Int {
            val idx = (((anchor * LAYERS + layer) * PATCH_MODES + mode) * POINTS) + point
            return envelope[idx].toInt() and 0xFF
        }

        fun phaseAt(anchor: Int, layer: Int, mode: Int): Int {
            val idx = (anchor * LAYERS + layer) * PATCH_MODES + mode
            return phase[idx].toInt() and 0xFF
        }
    }

    private class Voice(
        val pitch: Int,
        val count: Int,
        val onsetSamples: Double,
        val panL: Double,
        val panR: Double,
        val re0: DoubleArray,
        val im0: DoubleArray,
        val re1: DoubleArray,
        val im1: DoubleArray,
        val cr0: DoubleArray,
        val ci0: DoubleArray,
        val cr1: DoubleArray,
        val ci1: DoubleArray,
        val amplitude: Array<DoubleArray>,
        val cur: DoubleArray,
        val step: DoubleArray,
        val drate: DoubleArray,
        val dfac: DoubleArray,
        val damp: DoubleArray,
        val dfloor: Double,
        var keyDown: Boolean = true,
        var age: Long = 0L,
        var seg: Int = -1,
        var segEnd: Long = 0L,
        var releaseSamples: Long = 0L,
    )

    private val lock = Any()
    private val voices = ArrayList<Voice>(maxVoices)
    private var sustainDown = false
    private val sr = sampleRate.toDouble()

    fun activeVoiceCount(): Int = synchronized(lock) { voices.size }

    override fun noteOn(pitch: Int, velocity: Int) {
        val midi = pitch.coerceIn(21, 108).toDouble()
        val velRaw = velocity.coerceIn(1, 127).toDouble()
        val key = ((midi - 21.0) / 3.0).coerceIn(0.0, (ANCHORS - 1).toDouble())
        val lo = key.toInt()
        val hi = if (lo < ANCHORS - 1) lo + 1 else lo
        val t = key - lo

        val vel = ((velRaw - 48.0) / 52.0).coerceIn(0.0, 1.0)
        val extra = when {
            velRaw < 48.0 -> (velRaw / 48.0).pow(1.5)
            velRaw > 100.0 -> (velRaw / 100.0).pow(1.3)
            else -> 1.0
        }

        val f1 = 440.0 * 2.0.pow((midi - 69.0) / 12.0) * mix(patch.tuningRatio[lo].toDouble(), patch.tuningRatio[hi].toDouble(), t)
        val onsetS = onsetSeconds(f1)
        val inharmB = exp(mix(ln(patch.tuningB[lo].toDouble().coerceAtLeast(1e-7)), ln(patch.tuningB[hi].toDouble().coerceAtLeast(1e-7)), t))

        val modeCap = maxModes.coerceIn(8, PATCH_MODES)
        val nyquist = sr * 0.44
        var count = 0
        for (k in 0 until modeCap) {
            val h = (k + 1).toDouble()
            val f = f1 * h * sqrt((1.0 + inharmB * h * h) / (1.0 + inharmB))
            if (f > nyquist) break
            count = k + 1
        }
        if (count == 0) return

        val re0 = DoubleArray(count)
        val im0 = DoubleArray(count)
        val re1 = DoubleArray(count)
        val im1 = DoubleArray(count)
        val cr0 = DoubleArray(count)
        val ci0 = DoubleArray(count)
        val cr1 = DoubleArray(count)
        val ci1 = DoubleArray(count)
        val amplitude = Array(count) { DoubleArray(POINTS) }
        val drate = DoubleArray(count)
        val dfac = DoubleArray(count) { 1.0 }
        val damp = DoubleArray(count) { 1.0 }

        val anchor = if (t < 0.5) lo else hi
        val layer = if (vel < 0.5) 0 else 1
        val twoPi = 2.0 * PI
        val dampRate = if (midi >= 90.0) 0.0 else 80.0 / 8.685889638 / sr
        val dfloor = 10.0.pow(-45.0 / 20.0)

        for (k in 0 until count) {
            val h = (k + 1).toDouble()
            val f = f1 * h * sqrt((1.0 + inharmB * h * h) / (1.0 + inharmB))
            for (j in 0 until POINTS) {
                val a = mix(patch.envAt(lo, 0, k, j).toDouble(), patch.envAt(lo, 1, k, j).toDouble(), vel)
                val b = mix(patch.envAt(hi, 0, k, j).toDouble(), patch.envAt(hi, 1, k, j).toDouble(), vel)
                amplitude[k][j] = 10.0.pow((mix(a, b, t) * 0.5 - 120.0) / 20.0) * extra * OUTPUT_GAIN
            }
            val ph = patch.phaseAt(anchor, layer, k) * (twoPi / 256.0)
            val cosPh = cos(ph)
            val sinPh = sin(ph)
            var offset = 0.045 + 0.00032 * f
            if (midi < 40.0) offset *= 0.3
            val w0 = twoPi * (f - offset) / sr
            val w1 = twoPi * (f + offset) / sr
            re0[k] = cosPh; im0[k] = sinPh
            re1[k] = cosPh; im1[k] = sinPh
            cr0[k] = cos(w0); ci0[k] = sin(w0)
            cr1[k] = cos(w1); ci1[k] = sin(w1)
            drate[k] = dampRate
        }

        val pitchFrac = (midi - 21.0) / 87.0
        val panPos = ((pitchFrac - 0.5) * 0.72).coerceIn(-0.6, 0.6)
        val angle = (panPos + 1.0) * (PI / 4.0)

        val voice = Voice(
            pitch = pitch.coerceIn(21, 108),
            count = count,
            onsetSamples = (onsetS * sr).coerceAtLeast(1.0),
            panL = cos(angle),
            panR = sin(angle),
            re0 = re0,
            im0 = im0,
            re1 = re1,
            im1 = im1,
            cr0 = cr0,
            ci0 = ci0,
            cr1 = cr1,
            ci1 = ci1,
            amplitude = amplitude,
            cur = DoubleArray(count),
            step = DoubleArray(count) { 1.0 },
            drate = drate,
            dfac = dfac,
            damp = damp,
            dfloor = dfloor,
        )

        synchronized(lock) {
            voices.removeAll { it.pitch == voice.pitch }
            if (voices.size >= maxVoices) {
                val victimIdx = voices.indices.minWithOrNull(
                    compareBy<Int> { if (!voices[it].keyDown) 0 else 1 }
                        .thenByDescending { voices[it].age },
                ) ?: 0
                voices.removeAt(victimIdx)
            }
            voices.add(voice)
        }
    }

    override fun noteOff(pitch: Int) {
        synchronized(lock) {
            for (v in voices) {
                if (v.pitch == pitch && v.keyDown) {
                    v.keyDown = false
                    refreshDamperLocked(v)
                }
            }
        }
    }

    override fun setSustainPedal(down: Boolean) {
        synchronized(lock) {
            sustainDown = down
            for (v in voices) {
                refreshDamperLocked(v)
            }
        }
    }

    override fun allNotesOff() {
        synchronized(lock) {
            sustainDown = false
            for (v in voices) {
                v.keyDown = false
                refreshDamperLocked(v)
            }
        }
    }

    override fun clear() {
        synchronized(lock) {
            voices.clear()
            sustainDown = false
        }
    }

    private fun refreshDamperLocked(v: Voice) {
        val engage = if (v.keyDown || sustainDown) 0.0 else 1.0
        for (k in 0 until v.count) {
            v.dfac[k] = exp(-engage * v.drate[k])
        }
    }

    override fun renderStereo(left: FloatArray, right: FloatArray): Boolean {
        val frames = minOf(left.size, right.size)
        var anyAudible = false
        val maxReleaseSamples = (sr * 0.45).toLong()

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
                    val dampedOut = !v.keyDown && !sustainDown && (
                        (v.pitch < 90 && v.releaseSamples > maxReleaseSamples) ||
                            (v.pitch >= 90 && v.age > (sr * 3.0).toLong())
                        )
                    if (dampedOut || v.age > (sr * 8.0).toLong()) {
                        voices.removeAt(idx)
                        continue
                    }

                    if (v.age >= v.segEnd) {
                        val j = if (v.seg < 0) 0 else v.seg + 1
                        if (j <= POINTS - 2) {
                            val len = ((TIMES[j + 1] - TIMES[j]) * sr).coerceAtLeast(1.0)
                            v.seg = j
                            v.segEnd = (TIMES[j + 1] * sr).toLong()
                            for (k in 0 until v.count) {
                                val e0 = v.amplitude[k][j].coerceAtLeast(1e-12)
                                val e1 = v.amplitude[k][j + 1].coerceAtLeast(1e-12)
                                v.cur[k] = e0
                                v.step[k] = (e1 / e0).pow(1.0 / len)
                            }
                        } else {
                            v.seg = j
                            v.segEnd = Long.MAX_VALUE
                            for (k in 0 until v.count) {
                                val e0 = v.amplitude[k][POINTS - 2]
                                val e1 = v.amplitude[k][POINTS - 1]
                                if (e1 > e0) {
                                    v.cur[k] = e1
                                    v.step[k] = exp(-1.0 / sr)
                                }
                            }
                        }
                    }

                    var sum = 0.0
                    for (k in 0 until v.count) {
                        var amp = v.cur[k]
                        v.cur[k] = amp * v.step[k]
                        amp *= v.damp[k]
                        if (v.damp[k] > v.dfloor) {
                            v.damp[k] *= v.dfac[k]
                        }

                        val r0 = v.re0[k]; val i0 = v.im0[k]
                        val r1 = v.re1[k]; val i1 = v.im1[k]
                        sum += amp * (r0 * 0.75 + r1 * 0.25)

                        v.re0[k] = r0 * v.cr0[k] - i0 * v.ci0[k]
                        v.im0[k] = r0 * v.ci0[k] + i0 * v.cr0[k]
                        v.re1[k] = r1 * v.cr1[k] - i1 * v.ci1[k]
                        v.im1[k] = r1 * v.ci1[k] + i1 * v.cr1[k]
                    }

                    val onset = if (v.age < v.onsetSamples) {
                        0.5 - 0.5 * cos(PI * v.age.toDouble() / v.onsetSamples)
                    } else {
                        1.0
                    }
                    val sample = sum * onset
                    sumL += sample * v.panL
                    sumR += sample * v.panR

                    v.age++
                    if (!v.keyDown && !sustainDown) v.releaseSamples++
                    idx++
                }

                val outL = sumL.toFloat()
                val outR = sumR.toFloat()
                left[i] = outL
                right[i] = outR
                if (outL != 0f || outR != 0f) anyAudible = true
            }
        }
        return anyAudible
    }

    companion object {
        const val ASSET_PATH = "synth/pf_salamander.bin"
        private const val ANCHORS = 30
        private const val LAYERS = 2
        private const val PATCH_MODES = 64
        private const val POINTS = 10
        private const val OUTPUT_GAIN = 2.6
        private val TIMES = doubleArrayOf(0.0, 0.015, 0.04, 0.09, 0.2, 0.45, 0.9, 1.8, 3.6, 6.0)

        private fun mix(a: Double, b: Double, t: Double): Double = a + (b - a) * t

        private fun onsetSeconds(f1: Double): Double {
            val t = if (f1 < 131.0) {
                0.022 * (131.0 / f1).pow(0.4)
            } else {
                0.004 * (131.0 / f1).pow(1.2) + 0.002
            }
            return t.coerceIn(0.002, 0.045)
        }

        fun decodePatchBytes(bytes: ByteArray): Patch {
            val expectedBytes = ANCHORS * 2 * 4 + ANCHORS * LAYERS * PATCH_MODES * POINTS + ANCHORS * LAYERS * PATCH_MODES
            require(bytes.size >= expectedBytes) { "pf_salamander.bin too small: ${bytes.size} < $expectedBytes" }
            val bb = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
            val tuningRatio = FloatArray(ANCHORS)
            val tuningB = FloatArray(ANCHORS)
            for (i in 0 until ANCHORS) {
                tuningRatio[i] = bb.float
                tuningB[i] = bb.float
            }
            val envSize = ANCHORS * LAYERS * PATCH_MODES * POINTS
            val envelope = ByteArray(envSize)
            bb.get(envelope)
            val phaseSize = ANCHORS * LAYERS * PATCH_MODES
            val phase = ByteArray(phaseSize)
            bb.get(phase)
            return Patch(tuningRatio, tuningB, envelope, phase)
        }
    }
}
