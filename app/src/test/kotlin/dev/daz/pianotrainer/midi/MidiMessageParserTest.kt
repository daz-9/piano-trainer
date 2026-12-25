package dev.daz.pianotrainer.midi

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MidiMessageParserTest {

    private fun bytes(vararg values: Int): ByteArray =
        ByteArray(values.size) { values[it].toByte() }

    @Test
    fun parsesNoteOnAndNoteOff() {
        val parser = MidiMessageParser()
        val events = parser.parse(bytes(0x90, 60, 100, 0x80, 60, 64), timestampNanos = 42L)
        assertEquals(2, events.size)
        assertEquals(MidiEvent.NoteOn(42L, 0, 60, 100), events[0])
        assertEquals(MidiEvent.NoteOff(42L, 0, 60, 64), events[1])
    }

    @Test
    fun normalizesNoteOnVelocityZeroToNoteOff() {
        val parser = MidiMessageParser()
        val events = parser.parse(bytes(0x92, 64, 80, 0x92, 64, 0))
        assertEquals(2, events.size)
        assertEquals(MidiEvent.NoteOn(0L, 2, 64, 80), events[0])
        assertEquals(MidiEvent.NoteOff(0L, 2, 64, 0), events[1])
    }

    @Test
    fun supportsRunningStatusAcrossPackets() {
        val parser = MidiMessageParser()
        val first = parser.parse(bytes(0x90, 60, 90))
        val second = parser.parse(bytes(64, 85, 67, 0))
        assertEquals(listOf(MidiEvent.NoteOn(0L, 0, 60, 90)), first)
        assertEquals(
            listOf(
                MidiEvent.NoteOn(0L, 0, 64, 85),
                MidiEvent.NoteOff(0L, 0, 67, 0),
            ),
            second,
        )
    }

    @Test
    fun ignoresRealtimeBytesWithoutBreakingRunningStatus() {
        val parser = MidiMessageParser()
        val events = parser.parse(bytes(0x90, 0xFE, 60, 0xF8, 110, 0xFE, 62, 95))
        assertEquals(
            listOf(
                MidiEvent.NoteOn(0L, 0, 60, 110),
                MidiEvent.NoteOn(0L, 0, 62, 95),
            ),
            events,
        )
    }

    @Test
    fun parsesSustainPedalControlChange() {
        val parser = MidiMessageParser()
        val events = parser.parse(bytes(0xB0, 64, 127, 64, 0))
        assertEquals(
            listOf(
                MidiEvent.ControlChange(0L, 0, 64, 127),
                MidiEvent.ControlChange(0L, 0, 64, 0),
            ),
            events,
        )
    }

    @Test
    fun skipsSysExAndClearsRunningStatus() {
        val parser = MidiMessageParser()
        val events = parser.parse(
            bytes(0x90, 60, 100, 0xF0, 0x41, 0x10, 0xF7, 62, 100, 0x90, 64, 90),
        )
        assertEquals(
            listOf(
                MidiEvent.NoteOn(0L, 0, 60, 100),
                MidiEvent.NoteOn(0L, 0, 64, 90),
            ),
            events,
        )
    }

    @Test
    fun formatsNoteNamesAndBlackKeys() {
        assertEquals("A0", MidiConstants.noteName(21))
        assertEquals("C4", MidiConstants.noteName(60))
        assertEquals("C#4", MidiConstants.noteName(61))
        assertEquals("C8", MidiConstants.noteName(108))
        assertTrue(MidiConstants.isBlackKey(61))
        assertEquals(false, MidiConstants.isBlackKey(60))
    }
}
