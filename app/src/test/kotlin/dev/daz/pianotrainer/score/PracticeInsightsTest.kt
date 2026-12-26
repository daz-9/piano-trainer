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

    @Test
    fun tracksChordSpreadAndRhLhSyncAndAggregatesCrossPiece() {
        val t1 = PracticeInsightsTracker()
        // Bass C3 (48) at 100ms, Treble C4 (60) at 120ms, E4 (64) at 130ms -> spread = 30ms, RH-LH = +25ms
        t1.recordChordTiming(
            mapOf(
                48 to 100_000_000L,
                60 to 120_000_000L,
                64 to 130_000_000L,
            ),
        )
        t1.recordWrongNote(setOf(48), 50, 1, 1)

        val s1 = t1.summary()
        assertEquals(1, s1.chordSpreadSamples)
        assertEquals(30L, s1.avgChordSpreadMs)
        assertEquals(1, s1.handSyncSamples)
        assertEquals(25L, s1.avgRhMinusLhMs)

        val t2 = PracticeInsightsTracker()
        t2.recordChordTiming(mapOf(48 to 200_000_000L, 64 to 210_000_000L)) // spread=10ms, RH-LH=+10ms
        t2.recordWrongNote(setOf(48), 50, 2, 2)

        val cross = PracticeInsightsTracker.aggregateCrossPiece(listOf(t1.exportState(), t2.exportState()))
        assertEquals(2, cross.piecesTracked)
        assertEquals(2, cross.totalMisses)
        assertEquals(2, cross.bassMisses)
        assertEquals(20L, cross.avgChordSpreadMs)
        assertEquals(17L, cross.avgRhMinusLhMs)
        assertEquals(2, cross.topSubstitutions.first().count)
    }
}
