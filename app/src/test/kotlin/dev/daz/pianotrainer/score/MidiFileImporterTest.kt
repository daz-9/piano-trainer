package dev.daz.pianotrainer.score

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MidiFileImporterTest {

    @Test
    fun importsSmfType0SingleTrackAsBothHandsAndUsesFallbackTitle() {
        val track = listOf(
            0x00, 0x90, 60, 80,
            0x83, 0x60, 0x80, 60, 0, // 480 ticks
            0x00, 0x90, 64, 85,
            0x83, 0x60, 0x90, 64, 0, // Note On vel 0 = Note Off
            0x00, 0xFF, 0x2F, 0x00,
        )
        val bytes = buildSmf(format = 0, tpq = 480, tracks = listOf(track))
        val score = MidiFileImporter.import(bytes, fallbackTitle = "My Piece")

        assertEquals("My Piece", score.title)
        assertEquals(0, score.smfFormat)
        assertEquals(1, score.parts.size)
        assertEquals(HandAssignment.BOTH, score.parts[0].defaultHand)
        assertEquals(listOf(60, 64), score.parts[0].notes.map { it.pitch })
        assertEquals(480L, score.parts[0].notes[0].durationTicks)
        assertEquals(480L, score.parts[0].notes[1].startTick)
    }

    @Test
    fun closesOrphanedNoteOnCleanlyAtEndOfTrack() {
        val track = listOf(
            0x00, 0x90, 60, 90, // Never receives Note Off
            0x83, 0x60, 0x90, 64, 90,
            0x83, 0x60, 0x80, 64, 0, // Track ends at tick 960
            0x00, 0xFF, 0x2F, 0x00,
        )
        val bytes = buildSmf(format = 0, tpq = 480, tracks = listOf(track))
        val score = MidiFileImporter.import(bytes)

        val notes = score.parts[0].notes
        assertEquals(2, notes.size)
        val orphan = notes.first { it.pitch == 60 }
        assertEquals(0L, orphan.startTick)
        assertEquals(960L, orphan.durationTicks)
    }

    @Test
    fun matchesOverlappingSamePitchNotesFifo() {
        val track = listOf(
            0x00, 0x90, 60, 90,       // Note A starts at 0
            0x81, 0x70, 0x90, 60, 70, // Note B starts at 240
            0x81, 0x70, 0x80, 60, 0,  // First Note Off at 480 -> closes Note A (dur 480)
            0x81, 0x70, 0x80, 60, 0,  // Second Note Off at 720 -> closes Note B (dur 480)
            0x00, 0xFF, 0x2F, 0x00,
        )
        val bytes = buildSmf(format = 0, tpq = 480, tracks = listOf(track))
        val score = MidiFileImporter.import(bytes)

        val notes = score.parts[0].notes
        assertEquals(2, notes.size)
        assertEquals(0L, notes[0].startTick)
        assertEquals(480L, notes[0].durationTicks)
        assertEquals(90, notes[0].velocity)
        assertEquals(240L, notes[1].startTick)
        assertEquals(480L, notes[1].durationTicks)
        assertEquals(70, notes[1].velocity)
    }

    @Test
    fun mutesPercussionChannel9AndInfersHandsByAveragePitch() {
        // Track 0: generic name, high pitch -> RIGHT
        val t0 = listOf(
            0x00, 0x90, 72, 80,
            0x83, 0x60, 0x80, 72, 0,
            0x00, 0xFF, 0x2F, 0x00,
        )
        // Track 1: generic name, low pitch -> LEFT
        val t1 = listOf(
            0x00, 0x90, 48, 80,
            0x83, 0x60, 0x80, 48, 0,
            0x00, 0xFF, 0x2F, 0x00,
        )
        // Track 2: channel 9 drums -> isPercussion=true, MUTE
        val t2 = listOf(
            0x00, 0x99, 36, 100,
            0x81, 0x70, 0x89, 36, 0,
            0x00, 0xFF, 0x2F, 0x00,
        )
        val bytes = buildSmf(format = 1, tpq = 480, tracks = listOf(t0, t1, t2))
        val score = MidiFileImporter.import(bytes)

        assertEquals(3, score.parts.size)
        assertEquals(HandAssignment.RIGHT, score.parts[0].defaultHand)
        assertFalse(score.parts[0].isPercussion)
        assertEquals(HandAssignment.LEFT, score.parts[1].defaultHand)
        assertFalse(score.parts[1].isPercussion)
        assertEquals(HandAssignment.MUTE, score.parts[2].defaultHand)
        assertTrue(score.parts[2].isPercussion)
    }

    @Test
    fun deduplicatesConsecutiveIdenticalSustainPedalEvents() {
        val track = listOf(
            0x00, 0xB0, 64, 127,      // Down at 0
            0x81, 0x70, 0xB0, 64, 100, // Still down at 240 (should be deduplicated)
            0x00, 0x90, 60, 80,
            0x81, 0x70, 0xB0, 64, 0,  // Up at 480
            0x81, 0x70, 0xB0, 64, 10, // Still up at 720 (should be deduplicated)
            0x00, 0x80, 60, 0,
            0x00, 0xFF, 0x2F, 0x00,
        )
        val bytes = buildSmf(format = 0, tpq = 480, tracks = listOf(track))
        val score = MidiFileImporter.import(bytes)

        assertEquals(2, score.pedalMarkings.size)
        assertEquals(PedalMarking(tick = 0L, isDown = true), score.pedalMarkings[0])
        assertEquals(PedalMarking(tick = 480L, isDown = false), score.pedalMarkings[1])
    }

    @Test
    fun fallsBackToLatin1ForNonUtf8TrackTitle() {
        // "Étude" in ISO-8859-1: 0xC9, 't', 'u', 'd', 'e'
        val track = listOf(
            0x00, 0xFF, 0x03, 0x05, 0xC9, 't'.code, 'u'.code, 'd'.code, 'e'.code,
            0x00, 0x90, 60, 80,
            0x83, 0x60, 0x80, 60, 0,
            0x00, 0xFF, 0x2F, 0x00,
        )
        val bytes = buildSmf(format = 0, tpq = 480, tracks = listOf(track))
        val score = MidiFileImporter.import(bytes, fallbackTitle = "Fallback")

        assertEquals("Étude", score.title)
    }

    private fun buildSmf(format: Int, tpq: Int, tracks: List<List<Int>>): ByteArray {
        val out = ArrayList<Byte>()
        fun addBytes(vararg vals: Int) = vals.forEach { out.add(it.toByte()) }
        fun addChunk(id: String, body: List<Int>) {
            id.forEach { out.add(it.code.toByte()) }
            val n = body.size
            addBytes((n shr 24) and 0xFF, (n shr 16) and 0xFF, (n shr 8) and 0xFF, n and 0xFF)
            body.forEach { out.add(it.toByte()) }
        }

        addChunk(
            "MThd",
            listOf(
                (format shr 8) and 0xFF,
                format and 0xFF,
                (tracks.size shr 8) and 0xFF,
                tracks.size and 0xFF,
                (tpq shr 8) and 0xFF,
                tpq and 0xFF,
            ),
        )
        tracks.forEach { addChunk("MTrk", it) }
        return out.toByteArray()
    }
}
