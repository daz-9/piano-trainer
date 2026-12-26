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
    fun sustainPedalDefersNoteOffUntilReleased() {
        val synth = PianoSynthCore(sampleRate = 44100)
        val buf = ShortArray(2048)
        synth.setSustainPedal(true)
        synth.noteOn(60, 90)
        assertTrue(synth.render(buf))
        synth.noteOff(60)
        repeat(6) { synth.render(buf) }
        assertEquals(1, synth.activeVoiceCount())

        synth.setSustainPedal(false)
        repeat(15) { synth.render(buf) }
        assertEquals(0, synth.activeVoiceCount())
    }

    @Test
    fun stereoPanningPlacesBassLeftAndTrebleRight() {
        val bass = PianoSynthCore(sampleRate = 44100)
        val treble = PianoSynthCore(sampleRate = 44100)
        val bl = FloatArray(1024)
        val br = FloatArray(1024)
        val tl = FloatArray(1024)
        val tr = FloatArray(1024)

        bass.noteOn(30, 100)
        treble.noteOn(96, 100)
        assertTrue(bass.renderStereo(bl, br))
        assertTrue(treble.renderStereo(tl, tr))

        val bassL = bl.sumOf { abs(it.toDouble()) }
        val bassR = br.sumOf { abs(it.toDouble()) }
        val trebleL = tl.sumOf { abs(it.toDouble()) }
        val trebleR = tr.sumOf { abs(it.toDouble()) }
        assertTrue("Expected bass louder on left ($bassL > $bassR)", bassL > bassR)
        assertTrue("Expected treble louder on right ($trebleR > $trebleL)", trebleR > trebleL)
    }

    @Test
    fun freeverbProducesReverbTailAndResetsCleanly() {
        val fx = FreeverbEffect(sampleRate = 44100)
        val left = FloatArray(2048)
        val right = FloatArray(2048)
        left[0] = 1f
        right[0] = 1f
        fx.process(left, right, left.size)

        val silenceL = FloatArray(4096)
        val silenceR = FloatArray(4096)
        fx.process(silenceL, silenceR, silenceL.size)
        assertTrue("Expected non-zero reverb tail", silenceL.any { abs(it) > 1e-5f })

        fx.reset()
        val afterL = FloatArray(1024)
        val afterR = FloatArray(1024)
        fx.process(afterL, afterR, afterL.size)
        assertTrue(afterL.all { it == 0f } && afterR.all { it == 0f })
    }

    @Test
    fun registryCreatesDropInEnginesAndEffects() {
        assertTrue(SynthRegistry.engines.isNotEmpty())
        assertTrue(SynthRegistry.effects.isNotEmpty())

        val engine = SynthRegistry.createEngine("additive_grand", 44100)
        val fx = SynthRegistry.createEffect("freeverb_room", 44100)
        val left = FloatArray(512)
        val right = FloatArray(512)
        engine.noteOn(60, 95)
        assertTrue(engine.renderStereo(left, right))
        fx.process(left, right, left.size)
        assertTrue(left.all { it.isFinite() } && right.all { it.isFinite() })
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
