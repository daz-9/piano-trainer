package dev.daz.pianotrainer.score

import dev.daz.pianotrainer.midi.MidiEvent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PracticeSessionCoordinatorTest {

    private fun simpleEngine(): PracticeEngine {
        val score = DrillGenerator.build(
            DrillConfig(rootPitchClass = 0, mode = DrillMode.MAJOR, pattern = DrillPattern.SCALE, octaves = 1, hands = DrillHands.RIGHT),
        )
        return PracticeEngine(NotationMapper.prepare(score))
    }

    @Test
    fun ignoresNoteOnBelowVelocityCutoff() {
        val engine = simpleEngine()
        val coordinator = PracticeSessionCoordinator(initialTimeMs = 1_000L)
        val outcome = coordinator.onMidiEvent(
            event = MidiEvent.NoteOn(channel = 0, note = 60, velocity = 12, timestampNanos = 1_200_000_000L),
            nowMs = 1_200L,
            nowNanos = 1_200_000_000L,
            engine = engine,
            minHitVelocity = 24,
            durationTrackingEnabled = true,
            tempoModeActive = false,
            tempoPercent = 100,
            expectedStepAtMs = 0L,
            durationTracker = DurationTracker(),
            rhythmTracker = RhythmTracker(),
            insightsTracker = PracticeInsightsTracker(),
        )
        assertEquals(0, outcome.snapshot.stepIndex)
        assertFalse(outcome.insightsChanged)
    }

    @Test
    fun advancesStepOnCorrectNoteAndRecordsWrongNoteInsight() {
        val engine = simpleEngine()
        val coordinator = PracticeSessionCoordinator(initialTimeMs = 1_000L)
        val insights = PracticeInsightsTracker()
        val durationTracker = DurationTracker()
        val rhythmTracker = RhythmTracker()

        val wrong = coordinator.onMidiEvent(
            event = MidiEvent.NoteOn(channel = 0, note = 61, velocity = 80, timestampNanos = 1_100_000_000L),
            nowMs = 1_100L,
            nowNanos = 1_100_000_000L,
            engine = engine,
            minHitVelocity = 1,
            durationTrackingEnabled = false,
            tempoModeActive = false,
            tempoPercent = 100,
            expectedStepAtMs = 0L,
            durationTracker = durationTracker,
            rhythmTracker = rhythmTracker,
            insightsTracker = insights,
        )
        assertEquals(0, wrong.snapshot.stepIndex)
        assertTrue(wrong.insightsChanged)
        assertTrue(61 in wrong.snapshot.wrongPitches)

        val right = coordinator.onMidiEvent(
            event = MidiEvent.NoteOn(channel = 0, note = 60, velocity = 80, timestampNanos = 1_300_000_000L),
            nowMs = 1_300L,
            nowNanos = 1_300_000_000L,
            engine = engine,
            minHitVelocity = 1,
            durationTrackingEnabled = true,
            tempoModeActive = false,
            tempoPercent = 100,
            expectedStepAtMs = 0L,
            durationTracker = durationTracker,
            rhythmTracker = rhythmTracker,
            insightsTracker = insights,
        )
        assertEquals(1, right.snapshot.stepIndex)
        assertTrue(right.insightsChanged)
    }

    @Test
    fun tracksNoteDurationThroughSustainPedalRelease() {
        val engine = simpleEngine()
        val coordinator = PracticeSessionCoordinator(initialTimeMs = 0L)
        val durationTracker = DurationTracker()
        val rhythmTracker = RhythmTracker()
        val insights = PracticeInsightsTracker()

        coordinator.onMidiEvent(
            event = MidiEvent.ControlChange(channel = 0, controller = 64, value = 127, timestampNanos = 100_000_000L),
            nowMs = 100L,
            nowNanos = 100_000_000L,
            engine = engine,
            minHitVelocity = 1,
            durationTrackingEnabled = true,
            tempoModeActive = false,
            tempoPercent = 100,
            expectedStepAtMs = 0L,
            durationTracker = durationTracker,
            rhythmTracker = rhythmTracker,
            insightsTracker = insights,
        )
        coordinator.onMidiEvent(
            event = MidiEvent.NoteOn(channel = 0, note = 60, velocity = 80, timestampNanos = 200_000_000L),
            nowMs = 200L,
            nowNanos = 200_000_000L,
            engine = engine,
            minHitVelocity = 1,
            durationTrackingEnabled = true,
            tempoModeActive = false,
            tempoPercent = 100,
            expectedStepAtMs = 0L,
            durationTracker = durationTracker,
            rhythmTracker = rhythmTracker,
            insightsTracker = insights,
        )
        coordinator.onMidiEvent(
            event = MidiEvent.NoteOff(channel = 0, note = 60, velocity = 0, timestampNanos = 350_000_000L),
            nowMs = 350L,
            nowNanos = 350_000_000L,
            engine = engine,
            minHitVelocity = 1,
            durationTrackingEnabled = true,
            tempoModeActive = false,
            tempoPercent = 100,
            expectedStepAtMs = 0L,
            durationTracker = durationTracker,
            rhythmTracker = rhythmTracker,
            insightsTracker = insights,
        )
        val pedalUp = coordinator.onMidiEvent(
            event = MidiEvent.ControlChange(channel = 0, controller = 64, value = 0, timestampNanos = 550_000_000L),
            nowMs = 550L,
            nowNanos = 550_000_000L,
            engine = engine,
            minHitVelocity = 1,
            durationTrackingEnabled = true,
            tempoModeActive = false,
            tempoPercent = 100,
            expectedStepAtMs = 0L,
            durationTracker = durationTracker,
            rhythmTracker = rhythmTracker,
            insightsTracker = insights,
        )
        assertNotNull(pedalUp.durationSummary)
        assertEquals(1, pedalUp.durationSummary!!.sampleCount)
    }

    @Test
    fun applyFingeringOverlaysRespectsPrecedence() {
        val baseNote = NoteEvent(
            pitch = 60,
            velocity = 80,
            startTick = 0L,
            durationTicks = 480L,
            startMs = 0.0,
            durationMs = 500.0,
            channel = 0,
            trackIndex = 0,
            fingering = 2,
        )
        val unFingeredNote = baseNote.copy(pitch = 64, startTick = 480L, fingering = null)
        val overrideNote = baseNote.copy(pitch = 67, startTick = 960L, fingering = 4)

        val steps = listOf(
            PracticeStep(
                index = 0,
                startTick = 0L,
                measureNumber = 1,
                beatInMeasure = 0.0,
                notes = listOf(
                    StaffNote(baseNote, HandAssignment.RIGHT, StaffClef.TREBLE, SpelledPitch(0, 0, false)),
                    StaffNote(unFingeredNote, HandAssignment.RIGHT, StaffClef.TREBLE, SpelledPitch(2, 0, false)),
                    StaffNote(overrideNote, HandAssignment.RIGHT, StaffClef.TREBLE, SpelledPitch(4, 0, false)),
                ),
            ),
        )
        val autoOverlay = mapOf(
            Triple(0, 0L, 60) to 1, // ignored: score already has fingering 2
            Triple(0, 480L, 64) to 3, // applied: score has null
            Triple(0, 960L, 67) to 1, // ignored: override wins
        )
        val overrides = mapOf("0:960:67" to 5)

        val result = PracticeSessionCoordinator.applyFingeringOverlays(steps, autoOverlay, overrides)
        assertEquals(2, result[0].notes[0].event.fingering)
        assertEquals(3, result[0].notes[1].event.fingering)
        assertEquals(5, result[0].notes[2].event.fingering)
    }
}
