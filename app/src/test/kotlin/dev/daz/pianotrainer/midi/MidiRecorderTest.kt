package dev.daz.pianotrainer.midi

import dev.daz.pianotrainer.score.MidiFileImporter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

class MidiRecorderTest {

    @Test
    fun generatesIsoTimestampScoreNameWhenUnnamed() {
        val name = MidiRecorder.defaultRecordingName(
            scoreTitle = "Ode to Joy (Sample)",
            instant = Instant.parse("2026-12-25T16:43:12Z"),
        )
        assertEquals("2026-12-25T16-43-12Z_Ode_to_Joy_(Sample)", name)
    }

    @Test
    fun encodesRecordedEventsIntoValidSmfReadableByImporter() {
        val recorder = MidiRecorder()
        recorder.start(nowMs = 1_000L)
        recorder.record(MidiEvent.ControlChange(0L, 0, MidiConstants.CC_SUSTAIN, 127), nowMs = 1_000L)
        recorder.record(MidiEvent.NoteOn(0L, 0, 60, 92), nowMs = 1_000L)
        recorder.record(MidiEvent.NoteOff(0L, 0, 60, 0), nowMs = 1_500L)
        recorder.record(MidiEvent.NoteOn(0L, 0, 64, 88), nowMs = 1_600L)
        recorder.record(MidiEvent.NoteOff(0L, 0, 64, 0), nowMs = 2_100L)
        val finished = recorder.stop(nowMs = 2_100L)

        assertEquals(2, finished.noteCount)
        assertEquals(1_100L, finished.durationMs)

        val smf = MidiRecorder.encodeSmf(finished, trackName = "My Take")
        val imported = MidiFileImporter.import(smf)
        assertEquals("My Take", imported.title)
        assertEquals(0, imported.smfFormat)
        assertEquals(1, imported.parts.size)
        val notes = imported.parts[0].notes
        assertEquals(2, notes.size)
        assertEquals(60, notes[0].pitch)
        assertEquals(64, notes[1].pitch)
        assertTrue(notes[0].durationMs in 450.0..550.0)
    }
}
