package dev.daz.pianotrainer.audio

import kotlin.math.roundToInt

/**
 * Pure-Kotlin port of Freeverb (public domain, originally by Jezar at Dreampoint).
 * 8 parallel lowpass-feedback comb filters + 4 series allpass filters per channel,
 * with a small stereo spread offset between L and R delay lines.
 */
class FreeverbEffect(
    val sampleRate: Int = 44100,
    roomSize: Float = 0.52f,
    damping: Float = 0.45f,
    wet: Float = 0.22f,
) : StereoAudioEffect {
    override val id: String = "freeverb_room"
    override val displayName: String = "Room"

    private val feedback: Float = (0.28f + roomSize.coerceIn(0f, 1f) * 0.70f)
    private val damp1: Float = damping.coerceIn(0f, 1f) * 0.4f
    private val damp2: Float = 1f - damp1
    private val wetGain: Float = wet.coerceIn(0f, 1f)
    private val dryGain: Float = 1f - wetGain * 0.35f

    private class Comb(size: Int) {
        val buf = FloatArray(size.coerceAtLeast(1))
        var idx = 0
        var filterStore = 0f

        fun process(input: Float, feedback: Float, damp1: Float, damp2: Float): Float {
            val output = buf[idx]
            filterStore = output * damp2 + filterStore * damp1
            buf[idx] = input + filterStore * feedback
            idx++
            if (idx >= buf.size) idx = 0
            return output
        }

        fun clear() {
            buf.fill(0f)
            idx = 0
            filterStore = 0f
        }
    }

    private class Allpass(size: Int) {
        val buf = FloatArray(size.coerceAtLeast(1))
        var idx = 0

        fun process(input: Float): Float {
            val bufOut = buf[idx]
            val output = -input + bufOut
            buf[idx] = input + bufOut * 0.5f
            idx++
            if (idx >= buf.size) idx = 0
            return output
        }

        fun clear() {
            buf.fill(0f)
            idx = 0
        }
    }

    private val scale = sampleRate / 44100.0
    private fun scaled(baseSamples: Int, spread: Int = 0): Int =
        ((baseSamples + spread) * scale).roundToInt().coerceAtLeast(1)

    private val combL = intArrayOf(1116, 1188, 1277, 1356, 1422, 1491, 1557, 1617)
        .map { Comb(scaled(it)) }.toTypedArray()
    private val combR = intArrayOf(1116, 1188, 1277, 1356, 1422, 1491, 1557, 1617)
        .map { Comb(scaled(it, STEREO_SPREAD)) }.toTypedArray()
    private val allpassL = intArrayOf(556, 441, 341, 225)
        .map { Allpass(scaled(it)) }.toTypedArray()
    private val allpassR = intArrayOf(556, 441, 341, 225)
        .map { Allpass(scaled(it, STEREO_SPREAD)) }.toTypedArray()

    override fun process(left: FloatArray, right: FloatArray, frames: Int) {
        val count = frames.coerceAtMost(minOf(left.size, right.size))
        for (i in 0 until count) {
            val inL = left[i]
            val inR = right[i]
            val monoIn = (inL + inR) * FIXED_GAIN

            var outL = 0f
            var outR = 0f
            for (c in combL) outL += c.process(monoIn, feedback, damp1, damp2)
            for (c in combR) outR += c.process(monoIn, feedback, damp1, damp2)
            for (a in allpassL) outL = a.process(outL)
            for (a in allpassR) outR = a.process(outR)

            left[i] = inL * dryGain + outL * wetGain
            right[i] = inR * dryGain + outR * wetGain
        }
    }

    override fun reset() {
        for (c in combL) c.clear()
        for (c in combR) c.clear()
        for (a in allpassL) a.clear()
        for (a in allpassR) a.clear()
    }

    private companion object {
        const val FIXED_GAIN = 0.015f
        const val STEREO_SPREAD = 23
    }
}
