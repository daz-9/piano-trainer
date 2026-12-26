package dev.daz.pianotrainer.score

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PracticeEngineTest {

    private fun makeNote(pitch: Int, hand: HandAssignment, tick: Long): StaffNote {
        val event = NoteEvent(
            pitch = pitch,
            velocity = 80,
            startTick = tick,
            durationTicks = 480L,
            startMs = tick.toDouble(),
            durationMs = 480.0,
            channel = 0,
            trackIndex = if (hand == HandAssignment.LEFT) 1 else 0,
        )
        val clef = if (hand == HandAssignment.LEFT) StaffClef.BASS else StaffClef.TREBLE
        return StaffNote(
            event = event,
            hand = hand,
            clef = clef,
            spelled = SpelledPitch(diatonicIndex = 28, accidental = 0, showAccidental = false),
        )
    }

    private fun buildPreparedScore(): PreparedScore {
        // Measure 1: step 0 = RH C4+E4 chord (60, 64), step 1 = LH C3 (48) + RH G4 (67)
        // Measure 2: step 2 = RH C5 (72), step 3 = LH G2 (43)
        val steps = listOf(
            PracticeStep(
                index = 0,
                startTick = 0L,
                measureNumber = 1,
                beatInMeasure = 0.0,
                notes = listOf(
                    makeNote(60, HandAssignment.RIGHT, 0L),
                    makeNote(64, HandAssignment.RIGHT, 0L),
                ),
            ),
            PracticeStep(
                index = 1,
                startTick = 480L,
                measureNumber = 1,
                beatInMeasure = 1.0,
                notes = listOf(
                    makeNote(48, HandAssignment.LEFT, 480L),
                    makeNote(67, HandAssignment.RIGHT, 480L),
                ),
            ),
            PracticeStep(
                index = 2,
                startTick = 1920L,
                measureNumber = 2,
                beatInMeasure = 0.0,
                notes = listOf(makeNote(72, HandAssignment.RIGHT, 1920L)),
            ),
            PracticeStep(
                index = 3,
                startTick = 2400L,
                measureNumber = 2,
                beatInMeasure = 1.0,
                notes = listOf(makeNote(43, HandAssignment.LEFT, 2400L)),
            ),
        )
        val score = Score(
            title = "Engine Test",
            smfFormat = 1,
            ticksPerQuarter = 480,
            parts = emptyList(),
            tempoChanges = listOf(TempoChange(0L, 500_000, 0.0)),
            timeSignatures = listOf(TimeSigChange(0L, 4, 4)),
            keySignatures = listOf(KeySigChange(0L, 0, false)),
            totalTicks = 2880L,
            durationMs = 3000.0,
        )
        val measures = listOf(
            MeasureInfo(1, 0L, 1920L, TimeSigChange(0L, 4, 4)),
            MeasureInfo(2, 1920L, 1920L, TimeSigChange(0L, 4, 4)),
        )
        return PreparedScore(score = score, steps = steps, measures = measures)
    }

    @Test
    fun chordProgressesOnlyWhenAllExpectedPitchesAreHeld() {
        val engine = PracticeEngine(buildPreparedScore())
        val initial = engine.snapshot()
        assertEquals(0, initial.stepIndex)
        assertEquals(setOf(60, 64), initial.expectedPitches)
        assertTrue(initial.matchedPitches.isEmpty())

        // Press first note of chord -> matched, does not advance yet.
        val partial = engine.onNoteOn(60)
        assertEquals(0, partial.stepIndex)
        assertEquals(setOf(60), partial.matchedPitches)
        assertTrue(partial.wrongPitches.isEmpty())

        // Press wrong note -> flagged as wrong, does not advance.
        val wrong = engine.onNoteOn(61)
        assertEquals(0, wrong.stepIndex)
        assertEquals(setOf(61), wrong.wrongPitches)
        engine.onNoteOff(61)

        // Complete the chord -> advances to step 1.
        val advanced = engine.onNoteOn(64)
        assertEquals(1, advanced.stepIndex)
        assertEquals(setOf(48, 67), advanced.expectedPitches)
        // Carryover keys (60, 64) still held from step 0 must NOT be flagged as wrong.
        assertTrue(advanced.wrongPitches.isEmpty())
    }

    @Test
    fun carryoverProtectionClearsOnRepressAndPreventsAccidentalAdvance() {
        // Two consecutive steps sharing pitch 60, then step 1 only needs 60.
        val steps = listOf(
            PracticeStep(0, 0L, 1, 0.0, listOf(makeNote(60, HandAssignment.RIGHT, 0L))),
            PracticeStep(1, 480L, 1, 1.0, listOf(makeNote(60, HandAssignment.RIGHT, 480L))),
        )
        val prepared = buildPreparedScore().copy(steps = steps)
        val engine = PracticeEngine(prepared)

        // Complete step 0 with 60 (held).
        val afterStep0 = engine.onNoteOn(60)
        assertEquals(1, afterStep0.stepIndex)
        assertFalse(afterStep0.isComplete)

        // Pressing a wrong key (62) while 60 is still held must NOT advance step 1.
        val wrongPress = engine.onNoteOn(62)
        assertEquals(1, wrongPress.stepIndex)
        assertFalse(wrongPress.isComplete)
        assertEquals(setOf(62), wrongPress.wrongPitches)
        engine.onNoteOff(62)

        // Release and re-press 60 -> completes step 1.
        engine.onNoteOff(60)
        val done = engine.onNoteOn(60)
        assertTrue(done.isComplete)
    }

    @Test
    fun handFilterAndMeasureLoopWorkIndependentlyOfAllHandSteps() {
        val engine = PracticeEngine(buildPreparedScore(), PracticeHandFilter.RIGHT)
        // Right hand appears in steps 0, 1, 2 (3 steps total).
        assertEquals(3, engine.steps().size)
        assertEquals(3, engine.allHandSteps().size)

        // Loop measure 1 only -> active steps = 2, allHandSteps still = 3.
        engine.setMeasureLoop(1, 1)
        assertEquals(2, engine.steps().size)
        assertEquals(3, engine.allHandSteps().size)

        // Complete step 0 (60 + 64) and step 1 (67) -> wraps back to step 0 instead of completing.
        engine.onNoteOn(60)
        engine.onNoteOn(64)
        engine.onNoteOff(60)
        engine.onNoteOff(64)
        val wrapped = engine.onNoteOn(67)
        assertEquals(0, wrapped.stepIndex)
        assertFalse(wrapped.isComplete)
        assertEquals(1, wrapped.loopStartMeasure)
        assertEquals(1, wrapped.loopEndMeasure)
    }

    @Test
    fun measureNavigationAndResetBehavePredictably() {
        val engine = PracticeEngine(buildPreparedScore())

        engine.nextMeasure()
        assertEquals(2, engine.snapshot().currentMeasure)
        assertEquals(2, engine.snapshot().stepIndex)

        engine.previousMeasure()
        assertEquals(1, engine.snapshot().currentMeasure)
        assertEquals(0, engine.snapshot().stepIndex)

        engine.jumpToStep(99)
        assertEquals(3, engine.snapshot().stepIndex)

        engine.onNoteOn(43)
        assertTrue(engine.snapshot().isComplete)

        engine.reset()
        assertFalse(engine.snapshot().isComplete)
        assertEquals(0, engine.snapshot().stepIndex)
    }

    @Test
    fun followsWrittenRepeatBarlinesAndVoltaEndings() {
        // Bar 1 (|:), Bar 2 (1. :|), Bar 3 (2.)
        val steps = listOf(
            PracticeStep(0, 0L, 1, 1.0, listOf(makeNote(60, HandAssignment.RIGHT, 0L))),
            PracticeStep(1, 1920L, 2, 1.0, listOf(makeNote(62, HandAssignment.RIGHT, 1920L))),
            PracticeStep(2, 3840L, 3, 1.0, listOf(makeNote(64, HandAssignment.RIGHT, 3840L))),
        )
        val repeats = listOf(
            MeasureRepeatInfo(measureNumber = 1, repeatStart = true),
            MeasureRepeatInfo(measureNumber = 2, repeatEnd = true, voltaLabel = "1.", voltaStart = true, voltaEnd = true),
            MeasureRepeatInfo(measureNumber = 3, voltaLabel = "2.", voltaStart = true, voltaEnd = true),
        )
        val base = buildPreparedScore()
        val prepared = PreparedScore(
            score = base.score.copy(repeatInfos = repeats),
            steps = steps,
            measures = listOf(
                MeasureInfo(1, 0L, 1920L, TimeSigChange(0L, 4, 4)),
                MeasureInfo(2, 1920L, 1920L, TimeSigChange(0L, 4, 4)),
                MeasureInfo(3, 3840L, 1920L, TimeSigChange(0L, 4, 4)),
            ),
        )
        val engine = PracticeEngine(prepared)

        // Pass 1: Bar 1 -> Bar 2 (1. :|) -> jumps back to Bar 1
        assertEquals(1, engine.snapshot().currentMeasure)
        engine.onNoteOn(60); engine.onNoteOff(60)
        assertEquals(2, engine.snapshot().currentMeasure)
        engine.onNoteOn(62); engine.onNoteOff(62)
        assertEquals(1, engine.snapshot().currentMeasure)

        // Pass 2: Bar 1 -> skips Bar 2 (1.) -> lands directly on Bar 3 (2.) -> completes
        engine.onNoteOn(60); engine.onNoteOff(60)
        assertEquals(3, engine.snapshot().currentMeasure)
        engine.onNoteOn(64); engine.onNoteOff(64)
        assertTrue(engine.snapshot().isComplete)

        // Reset clears repeat history so it repeats again.
        engine.reset()
        engine.onNoteOn(60); engine.onNoteOff(60)
        assertEquals(2, engine.snapshot().currentMeasure)
    }
}
