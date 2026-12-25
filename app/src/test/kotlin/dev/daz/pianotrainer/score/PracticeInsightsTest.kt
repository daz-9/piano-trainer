package dev.daz.pianotrainer.score

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PracticeInsightsTest {

    @Test
    fun tracksClosestNoteSubstitutionAndTransitionLoopRange() {
        val tracker = PracticeInsightsTracker()
        // Expected F#4 (66), user hits F4 (65) twice transitioning from bar 3 -> bar 4.
        tracker.recordWrongNote(expectedPitches = setOf(48, 66), wrongPitch = 65, fromMeasure = 3, toMeasure = 4)
        tracker.recordWrongNote(expectedPitches = setOf(48, 66), wrongPitch = 65, fromMeasure = 3, toMeasure = 4)
        tracker.recordStepCompleted(expectedPitches = setOf(48, 66), fromMeasure = 3, toMeasure = 4, elapsedMs = 1800L)

        val summary = tracker.summary()
        assertEquals(2, summary.totalMisses)
        assertEquals(1, summary.totalStepsCompleted)

        val topSub = summary.noteSubstitutions.first()
        assertEquals(66, topSub.expectedPitch)
        assertEquals(65, topSub.pressedPitch)
        assertEquals(2, topSub.count)

        val topTransition = summary.transitions.first()
        assertEquals(3..4, topTransition.loopRange)
        assertEquals(2, topTransition.missCount)
        assertEquals(1800L, topTransition.avgHesitationMs)

        val topChord = summary.chordIssues.first()
        assertEquals(setOf(48, 66), topChord.pitches)
        assertEquals(2, topChord.missCount)
    }

    @Test
    fun ignoresLongPausesInHesitationAverages() {
        val tracker = PracticeInsightsTracker(maxHesitationMs = 10_000L)
        // 45-second reading break must not skew average hesitation.
        tracker.recordStepCompleted(expectedPitches = setOf(60), fromMeasure = 1, toMeasure = 2, elapsedMs = 45_000L)

        val summary = tracker.summary()
        assertEquals(1, summary.totalStepsCompleted)
        assertTrue(summary.transitions.isEmpty())
    }
}
