package dev.daz.pianotrainer.score

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ScoreModelsTest {

    @Test
    fun tempoMapConvertsSingleAndMultipleTemposAccurately() {
        val tpq = 480
        // 120 BPM (500,000 us/q) from tick 0..480 -> 500 ms
        // 60 BPM (1,000,000 us/q) from tick 480..960 -> +1000 ms = 1500 ms
        val map = TempoMap.build(
            rawChanges = listOf(0L to 500_000, 480L to 1_000_000),
            ticksPerQuarter = tpq,
        )
        assertEquals(2, map.size)
        assertEquals(0.0, TempoMap.tickToMs(0L, map, tpq), 0.01)
        assertEquals(500.0, TempoMap.tickToMs(480L, map, tpq), 0.01)
        assertEquals(1500.0, TempoMap.tickToMs(960L, map, tpq), 0.01)
    }

    @Test
    fun midiFileImporterParsesSmfType1WithMetaEventsAndHands() {
        val midi = buildSimpleTwoHandSmfType1()
        val score = MidiFileImporter.import(midi, fallbackTitle = "Fallback")

        assertEquals(1, score.smfFormat)
        assertEquals(480, score.ticksPerQuarter)
        assertEquals(2, score.parts.size)

        val rh = score.parts[0]
        val lh = score.parts[1]
        assertEquals(HandAssignment.RIGHT, rh.defaultHand)
        assertEquals(HandAssignment.LEFT, lh.defaultHand)
        assertEquals(1, rh.noteCount)
        assertEquals(60, rh.notes[0].pitch)
        assertEquals(500.0, rh.notes[0].durationMs, 0.5)
        assertEquals(48, lh.notes[0].pitch)
        assertEquals(3, score.initialTimeSignature.numerator)
        assertEquals(4, score.initialTimeSignature.denominator)
        assertEquals(1, score.initialKeySignature.sharpsFlats) // G major
    }

    private fun buildSimpleTwoHandSmfType1(): ByteArray {
        val out = ArrayList<Byte>()
        fun addBytes(vararg vals: Int) = vals.forEach { out.add(it.toByte()) }
        fun addChunk(id: String, body: List<Byte>) {
            id.forEach { out.add(it.code.toByte()) }
            val n = body.size
            addBytes((n shr 24) and 0xFF, (n shr 16) and 0xFF, (n shr 8) and 0xFF, n and 0xFF)
            out.addAll(body)
        }

        // Header: format 1, 3 tracks, 480 TPQN
        addChunk("MThd", listOf(0, 1, 0, 3, 0x01, 0xE0).map { it.toByte() })

        // Track 0: tempo 120 BPM, 3/4 time sig, G major key sig, end of track
        val t0 = listOf(
            0x00, 0xFF, 0x51, 0x03, 0x07, 0xA1, 0x20, // 500,000 us/quarter
            0x00, 0xFF, 0x58, 0x04, 0x03, 0x02, 0x18, 0x08, // 3/4
            0x00, 0xFF, 0x59, 0x02, 0x01, 0x00, // G major (+1 sharp)
            0x00, 0xFF, 0x2F, 0x00,
        ).map { it.toByte() }
        addChunk("MTrk", t0)

        // Track 1: Right hand C4 quarter note (480 ticks = 0x83 0x60)
        val t1 = listOf(
            0x00, 0xFF, 0x03, 0x02, 'R'.code, 'H'.code,
            0x00, 0x90, 60, 90,
            0x83, 0x60, 0x90, 60, 0, // Note On velocity 0 = Note Off
            0x00, 0xFF, 0x2F, 0x00,
        ).map { it.toByte() }
        addChunk("MTrk", t1)

        // Track 2: Left hand C3 quarter note
        val t2 = listOf(
            0x00, 0xFF, 0x03, 0x02, 'L'.code, 'H'.code,
            0x00, 0x90, 48, 80,
            0x83, 0x60, 0x80, 48, 0,
            0x00, 0xFF, 0x2F, 0x00,
        ).map { it.toByte() }
        addChunk("MTrk", t2)

        return out.toByteArray()
    }

    @Test
    fun infersHairpinsFromMidiVelocityRamps() {
        val notes = listOf(
            NoteEvent(64, 64, 0L, 240L, 0.0, 250.0, 0, 0),
            NoteEvent(65, 69, 240L, 240L, 250.0, 250.0, 0, 0),
            NoteEvent(67, 74, 480L, 240L, 500.0, 250.0, 0, 0),
            NoteEvent(69, 80, 720L, 240L, 750.0, 250.0, 0, 0), // cresc 0..720
            NoteEvent(67, 75, 960L, 240L, 1000.0, 250.0, 0, 0),
            NoteEvent(65, 70, 1200L, 240L, 1250.0, 250.0, 0, 0),
            NoteEvent(64, 49, 1440L, 240L, 1500.0, 250.0, 0, 0), // dim 720..1440
        )
        val part = ScorePart(0, "Piano", setOf(0), false, notes, HandAssignment.RIGHT)
        val hairpins = MidiFileImporter.inferHairpinsFromVelocity(listOf(part))
        assertEquals(2, hairpins.size)
        assertTrue(hairpins[0].isCrescendo)
        assertEquals(0L, hairpins[0].startTick)
        assertEquals(720L, hairpins[0].endTick)
        assertFalse(hairpins[1].isCrescendo)
        assertEquals(720L, hairpins[1].startTick)
        assertEquals(1440L, hairpins[1].endTick)
    }
}
