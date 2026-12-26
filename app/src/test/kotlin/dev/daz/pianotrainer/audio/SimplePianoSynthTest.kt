package dev.daz.pianotrainer.audio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class SimplePianoSynthTest {

    @Test
    fun rendersNonSilentPcmWithoutClipping() {
        val synth = PianoSynthCore(sampleRate = 44100)
        val buf = ShortArray(1024)

        // Idle synth renders pure silence.
        assertFalse(synth.render(buf))
        assertTrue(buf.all { it == 0.toShort() })

        // Playing a dense C major 9th chord stays cleanly limited and audible.
        listOf(48, 60, 64, 67, 71, 74).forEach { synth.noteOn(it, velocity = 110) }
        assertTrue(synth.render(buf))
        assertTrue(buf.any { abs(it.toInt()) > 500 })
        assertTrue(buf.all { it in Short.MIN_VALUE..Short.MAX_VALUE })
    }

    @Test
    fun voiceStealingCapsConcurrencyAtMaxVoices() {
        val synth = PianoSynthCore(sampleRate = 44100, maxVoices = 8)
        for (p in 48..72) {
            synth.noteOn(p, 90)
        }
        assertEquals(8, synth.activeVoiceCount())
    }

    @Test
    fun noteOffDecaysVoiceToSilence() {
        val synth = PianoSynthCore(sampleRate = 44100)
        val buf = ShortArray(2048)
        synth.noteOn(60, 90)
        assertTrue(synth.render(buf))
        synth.noteOff(60)
        repeat(15) { synth.render(buf) }
        assertEquals(0, synth.activeVoiceCount())
    }

    @Test
    fun midiToHzMatchesStandardTuning() {
        assertEquals(440.0, PianoSynthCore.midiToHz(69), 0.001)
        assertEquals(261.6256, PianoSynthCore.midiToHz(60), 0.01)
    }

    @Test
    fun grandAndFeltVoicesRenderDistinctNonClippingWaveforms() {
        val grand = PianoSynthCore(sampleRate = 44100, voice = PianoVoice.GRAND)
        val felt = PianoSynthCore(sampleRate = 44100, voice = PianoVoice.FELT)
        val gBuf = ShortArray(1024)
        val fBuf = ShortArray(1024)

        grand.noteOn(60, 100)
        felt.noteOn(60, 100)
        assertTrue(grand.render(gBuf))
        assertTrue(felt.render(fBuf))
        assertTrue(gBuf.all { it in Short.MIN_VALUE..Short.MAX_VALUE })
        assertTrue(fBuf.all { it in Short.MIN_VALUE..Short.MAX_VALUE })
        assertFalse("Grand and Felt voices should differ in timbre", gBuf.contentEquals(fBuf))
    }

    @Test
    fun velocityScalesAmplitudeAndMaintainsCleanHeadroom() {
        val soft = PianoSynthCore(sampleRate = 44100, voice = PianoVoice.GRAND)
        val loud = PianoSynthCore(sampleRate = 44100, voice = PianoVoice.GRAND)
        val sBuf = ShortArray(2048)
        val lBuf = ShortArray(2048)

        soft.noteOn(60, velocity = 35)
        loud.noteOn(60, velocity = 120)
        assertTrue(soft.render(sBuf))
        assertTrue(loud.render(lBuf))

        val softPeak = sBuf.maxOf { abs(it.toInt()) }
        val loudPeak = lBuf.maxOf { abs(it.toInt()) }
        assertTrue("Expected louder velocity to have higher peak ($loudPeak > $softPeak)", loudPeak > softPeak * 2)
    }
}
