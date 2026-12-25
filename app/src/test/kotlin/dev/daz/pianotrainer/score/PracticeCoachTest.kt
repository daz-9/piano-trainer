package dev.daz.pianotrainer.score

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PracticeCoachTest {

    @Test
    fun diagnosesKeySignatureSlipsAndPrescribesSlowDrill() {
        val tracker = PracticeInsightsTracker()
        // G major (+1 sharp on F): user hits F4 (65) instead of F#4 (66) three times in bar 7 -> 8
        repeat(3) {
            tracker.recordWrongNote(expectedPitches = setOf(66), wrongPitch = 65, fromMeasure = 7, toMeasure = 8)
        }
        tracker.recordStepCompleted(expectedPitches = setOf(66), fromMeasure = 7, toMeasure = 8, elapsedMs = 2200L)

        val report = PracticeCoach.analyze(
            summary = tracker.summary(),
            keySignature = KeySigChange(0L, sharpsFlats = 1, isMinor = false),
        )

        assertTrue(report.diagnoses.any { it.title.contains("key signature", ignoreCase = true) })
        assertTrue(report.diagnoses.any { it.title.contains("Right-hand", ignoreCase = true) })

        val rx = report.prescription
        assertNotNull(rx)
        assertEquals(7..8, rx!!.loopRange)
        assertEquals(PracticeHandFilter.RIGHT, rx.suggestedHand)
        assertEquals(75, rx.suggestedTempoPercent)
    }

    @Test
    fun recommendsLeftHandIsolationWhenBassClefDominatesMisses() {
        val tracker = PracticeInsightsTracker()
        repeat(4) {
            tracker.recordWrongNote(expectedPitches = setOf(48, 64), wrongPitch = 47, fromMeasure = 1, toMeasure = 2)
        }
        val report = PracticeCoach.analyze(
            summary = tracker.summary(),
            keySignature = KeySigChange(0L, 0, false),
        )
        assertEquals(PracticeHandFilter.LEFT, report.prescription?.suggestedHand)
        assertEquals(60, report.prescription?.suggestedTempoPercent)
    }
}
