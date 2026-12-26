package dev.daz.pianotrainer.audio

import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.exp
import kotlin.math.pow

/**
 * Pure-Kotlin port of mda Piano (MIT License: Copyright (c) 2008 Paul Kellett;
 * JUCE port Copyright (c) 2021-2025 M.I. Hollemans).
 *
 * Uses the 15-keygroup 22050 Hz mono PCM sample table (`assets/synth/mda_piano.pcm`),
 * velocity-to-hardness keygroup shifting, first-order muffling filter, stretch tuning,
 * sustain pedal deferral, and stereo comb width enhancement.
 */
class MdaPianoEngine(
    private val waves: ShortArray,
    override val sampleRate: Int = 44100,
    preset: Preset = Preset.CONCERT,
) : PianoSynthEngine {

    data class Preset(
        val id: String,
        val displayName: String,
        val decay: Float,
        val release: Float,
        val hardness: Float,
        val velToHardness: Float,
        val muffle: Float,
        val velToMuffle: Float,
        val velCurve: Float,
        val stereoWidth: Float,
        val polyphony: Int,
        val fineTune: Float,
        val randomDetune: Float,
        val stretchTune: Float,
    ) {
        companion object {
            val MDA_PIANO = Preset(
                id = "mda_piano",
                displayName = "MDA Piano",
                decay = 0.500f, release = 0.500f, hardness = 0.500f, velToHardness = 0.500f,
                muffle = 0.803f, velToMuffle = 0.251f, velCurve = 0.376f, stereoWidth = 0.500f,
                polyphony = 24, fineTune = 0.500f, randomDetune = 0.246f, stretchTune = 0.500f,
            )
            val CONCERT = Preset(
                id = "mda_concert",
                displayName = "MDA Piano",
                decay = 0.648f, release = 0.500f, hardness = 0.500f, velToHardness = 0.500f,
                muffle = 0.450f, velToMuffle = 0.550f, velCurve = 0.500f, stereoWidth = 0.700f,
                polyphony = 28, fineTune = 0.500f, randomDetune = 0.200f, stretchTune = 0.600f,
            )
            val DARK = Preset(
                id = "mda_dark",
                displayName = "MDA Dark",
                decay = 0.500f, release = 0.602f, hardness = 0.000f, velToHardness = 0.500f,
                muffle = 0.304f, velToMuffle = 0.200f, velCurve = 0.336f, stereoWidth = 0.651f,
                polyphony = 24, fineTune = 0.500f, randomDetune = 0.317f, stretchTune = 0.500f,
            )
        }
    }

    override val id: String = preset.id
    override val displayName: String = preset.displayName

    private data class Keygroup(val root: Int, val high: Int, val pos: Int, val end: Int, val loop: Int)

    private class Voice {
        var note: Int = 0
        var delta: Int = 0
        var frac: Int = 0
        var pos: Int = 0
        var end: Int = 0
        var loop: Int = 0
        var env: Float = 0f
        var decay: Float = 0.99f
        var f0: Float = 0f
        var f1: Float = 0f
        var ff: Float = 0f
        var outl: Float = 0f
        var outr: Float = 0f
    }

    private val lock = Any()
    private val invSr = 1.0f / sampleRate.toFloat()
    private val voices = Array(MAX_VOICES) { Voice() }
    private var numActiveVoices = 0
    private var sustainDown = false
    private val volume = 0.42f
    private val muff = 160.0f

    private val polyphony = preset.polyphony.coerceIn(8, MAX_VOICES)
    private val envDecay: Float = run {
        var d = 2.0f * preset.decay
        if (d < 1.0f) d += 0.25f - 0.5f * preset.decay
        d
    }
    private val envRelease: Float = preset.release
    private val hardnessOffset: Int = (12.0f * preset.hardness - 6.0f).toInt()
    private val hardnessVelocity: Float = 0.12f * preset.velToHardness
    private val mufflingFilter: Float = preset.muffle
    private val mufflingVelocity: Float = preset.velToMuffle * preset.velToMuffle * 5.0f
    private val velocitySensitivity: Float = run {
        var v = 1.0f + preset.velCurve + preset.velCurve
        if (preset.velCurve < 0.25f) v -= 0.75f - 3.0f * preset.velCurve
        v
    }
    private val comb: Float = preset.stereoWidth * preset.stereoWidth
    private val trim: Float = 1.50f - 0.79f * comb
    private val width: Float = (0.04f * preset.stereoWidth).coerceAtMost(0.03f)
    private val fine: Float = preset.fineTune - 0.5f
    private val randomDetune: Float = 0.077f * (preset.randomDetune * 50.0f) * (preset.randomDetune * 50.0f) * 0.0004f
    private val stretch: Float = 0.000434f * (preset.stretchTune - 0.5f)

    private val delayMax = if (sampleRate > 64000) 0xFF else 0x7F
    private val combDelay = FloatArray(256)
    private var delayPos = 0

    fun activeVoiceCount(): Int = synchronized(lock) { numActiveVoices }

    override fun noteOn(pitch: Int, velocity: Int) {
        val clampedVel = velocity.coerceIn(1, 127)
        val clampedNote = pitch.coerceIn(12, 108)

        synchronized(lock) {
            val vl: Int = if (numActiveVoices < polyphony) {
                numActiveVoices++
            } else {
                var quietest = 0
                var minEnv = 99.0f
                for (v in 0 until polyphony) {
                    if (voices[v].env < minEnv) {
                        minEnv = voices[v].env
                        quietest = v
                    }
                }
                quietest
            }

            val k = (clampedNote - 60) * (clampedNote - 60)
            val r = randomDetune * ((k % 13).toFloat() - 6.5f)
            var semitones = fine + r
            if (clampedNote > 60) semitones += stretch * k.toFloat()

            var s = hardnessOffset
            if (clampedVel > 40) s += (hardnessVelocity * (clampedVel - 40).toFloat()).toInt()

            var kg = 0
            while (kg < KEYGROUPS.lastIndex && clampedNote > (KEYGROUPS[kg].high + s)) kg++
            val group = KEYGROUPS[kg]
            semitones += (clampedNote - group.root).toFloat()

            val step = 22050.0f * invSr * exp(0.05776226505f * semitones)
            val voice = voices[vl]
            voice.delta = (65536.0f * step).toInt().coerceAtLeast(1)
            voice.frac = 0
            voice.pos = group.pos.coerceIn(0, (waves.size - 2).coerceAtLeast(0))
            voice.end = group.end.coerceIn(voice.pos, (waves.size - 2).coerceAtLeast(0))
            voice.loop = group.loop.coerceAtLeast(1)
            voice.note = clampedNote

            var f = 50.0f + mufflingFilter * mufflingFilter * muff + mufflingVelocity * (clampedVel - 64).toFloat()
            val minF = 55.0f + 0.25f * clampedNote.toFloat()
            if (f < minF) f = minF
            if (f > 210.0f) f = 210.0f
            voice.ff = (f * f * invSr).coerceIn(0.001f, 0.99f)
            voice.f0 = 0f
            voice.f1 = 0f

            val w = width * (clampedNote - 60).toFloat()
            val p = volume * trim
            voice.outr = p * (1.0f + w)
            voice.outl = p * (1.0f - w)

            voice.env = (0.5f + velocitySensitivity) * (0.0078f * clampedVel).pow(velocitySensitivity)
            val decayNote = clampedNote.coerceAtLeast(44)
            voice.decay = exp(-invSr * exp(-0.6f + 0.033f * decayNote.toFloat() - envDecay))
        }
    }

    override fun noteOff(pitch: Int) {
        synchronized(lock) {
            releaseNoteLocked(pitch)
        }
    }

    override fun setSustainPedal(down: Boolean) {
        synchronized(lock) {
            sustainDown = down
            if (!down) {
                releaseNoteLocked(SUSTAIN_NOTE)
            }
        }
    }

    override fun allNotesOff() {
        synchronized(lock) {
            sustainDown = false
            for (v in 0 until numActiveVoices) {
                voices[v].decay = 0.99f
            }
        }
    }

    override fun clear() {
        synchronized(lock) {
            numActiveVoices = 0
            sustainDown = false
            combDelay.fill(0f)
            delayPos = 0
        }
    }

    private fun releaseNoteLocked(note: Int) {
        for (v in 0 until numActiveVoices) {
            val voice = voices[v]
            if (voice.note == note) {
                if (!sustainDown) {
                    if (note < 94 || note == SUSTAIN_NOTE) {
                        val effectiveNote = if (note == SUSTAIN_NOTE) 60 else note
                        voice.decay = exp(-invSr * exp(2.0f + 0.017f * effectiveNote.toFloat() - 2.0f * envRelease))
                    }
                } else {
                    voice.note = SUSTAIN_NOTE
                }
            }
        }
    }

    override fun renderStereo(left: FloatArray, right: FloatArray): Boolean {
        val frames = minOf(left.size, right.size)
        if (waves.size < 2) {
            left.fill(0f, 0, frames)
            right.fill(0f, 0, frames)
            return false
        }

        synchronized(lock) {
            if (numActiveVoices == 0) {
                left.fill(0f, 0, frames)
                right.fill(0f, 0, frames)
                return false
            }

            var anyAudible = false
            for (i in 0 until frames) {
                var l = 0f
                var r = 0f
                for (v in 0 until numActiveVoices) {
                    val voice = voices[v]
                    voice.frac += voice.delta
                    voice.pos += voice.frac ushr 16
                    voice.frac = voice.frac and 0xFFFF
                    if (voice.pos > voice.end) voice.pos -= voice.loop
                    if (voice.pos < 0 || voice.pos + 1 >= waves.size) continue

                    val s0 = waves[voice.pos].toInt()
                    val s1 = waves[voice.pos + 1].toInt()
                    val interp = s0 + ((voice.frac * (s1 - s0)) shr 16)
                    val x = voice.env * (interp / 32768.0f)
                    voice.env *= voice.decay

                    voice.f0 += voice.ff * (x + voice.f1 - voice.f0)
                    voice.f1 = x

                    l += voice.outl * voice.f0
                    r += voice.outr * voice.f0
                }
                if (l < -2.0f || l > 2.0f) l = 0f
                if (r < -2.0f || r > 2.0f) r = 0f

                combDelay[delayPos] = l + r
                delayPos = (delayPos + 1) and delayMax
                val cx = comb * combDelay[delayPos]
                val outL = l + cx
                val outR = r - cx
                left[i] = outL
                right[i] = outR
                if (outL != 0f || outR != 0f) anyAudible = true
            }

            var v = 0
            while (v < numActiveVoices) {
                if (voices[v].env < SILENCE) {
                    numActiveVoices--
                    if (v < numActiveVoices) {
                        val tmp = voices[v]
                        voices[v] = voices[numActiveVoices]
                        voices[numActiveVoices] = tmp
                    }
                } else {
                    v++
                }
            }
            return anyAudible
        }
    }

    companion object {
        const val ASSET_PATH = "synth/mda_piano.pcm"
        private const val MAX_VOICES = 32
        private const val SUSTAIN_NOTE = 128
        private const val SILENCE = 0.0001f

        private val KEYGROUPS = arrayOf(
            Keygroup(36, 37, 0, 36275, 14774),
            Keygroup(40, 41, 36278, 83135, 16268),
            Keygroup(43, 45, 83137, 146756, 33541),
            Keygroup(48, 49, 146758, 204997, 21156),
            Keygroup(52, 53, 204999, 244908, 17191),
            Keygroup(55, 57, 244910, 290978, 23286),
            Keygroup(60, 61, 290980, 342948, 18002),
            Keygroup(64, 65, 342950, 391750, 19746),
            Keygroup(67, 69, 391752, 436915, 22253),
            Keygroup(72, 73, 436917, 468807, 8852),
            Keygroup(76, 77, 468809, 492772, 9693),
            Keygroup(79, 81, 492774, 532293, 10596),
            Keygroup(84, 85, 532295, 560192, 6011),
            Keygroup(88, 89, 560194, 574121, 3414),
            Keygroup(93, 999, 574123, 586343, 2399),
        )

        fun decodePcmBytes(bytes: ByteArray): ShortArray {
            val count = bytes.size / 2
            val out = ShortArray(count)
            ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer().get(out)
            return out
        }
    }
}
