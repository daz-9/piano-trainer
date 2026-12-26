package dev.daz.pianotrainer.score

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RhythmTrackerTest {

    @Test
    fun bucketsEarlyOnTimeAndLateHitsAndComputesAverage() {
        val tracker = RhythmTracker(onTimeWindowMs = 85L, maxAcceptedDeltaMs = 600L)
        assertTrue(tracker.recordHit(hitAtMs = 1020L, expectedAtMs = 1000L))  // +20 ok
        assertTrue(tracker.recordHit(hitAtMs = 1880L, expectedAtMs = 2000L))  // -120 early
        assertTrue(tracker.recordHit(hitAtMs = 3130L, expectedAtMs = 3000L))  // +130 late
        assertFalse(tracker.recordHit(hitAtMs = 5000L, expectedAtMs = 4000L)) // ignored (>600ms)

        val s = tracker.summary()
        assertEquals(3, s.sampleCount)
        assertEquals(1, s.onTimeCount)
        assertEquals(1, s.earlyCount)
        assertEquals(1, s.lateCount)
        assertEquals(10, s.avgDeltaMs) // (20 - 120 + 130) / 3 = 10
        assertTrue(s.formatCompact().contains("+10 ms"))

        tracker.reset()
        assertEquals(0, tracker.summary().sampleCount)
        assertEquals("Timing: —", tracker.summary().formatCompact())
    }

    @Test
    fun durationTrackerRespectsSustainPedalAndClassifiesShortAndGoodHolds() {
        val dt = DurationTracker()
        // Short release: 200ms out of 500ms (40%) -> short
        dt.onNoteOn(60, atMs = 1000L, expectedDurationMs = 500.0)
        assertTrue(dt.onNoteOff(60, atMs = 1200L))
        assertEquals(1, dt.summary().shortCount)
        assertEquals(40, dt.summary().lastHoldPercent)

        // Sustain pedal held: key released at 150ms, pedal lifted at 500ms (100%) -> good!
        dt.onSustainPedal(127, atMs = 2000L)
        dt.onNoteOn(64, atMs = 2000L, expectedDurationMs = 500.0)
        assertFalse(dt.onNoteOff(64, atMs = 2150L)) // still sounding under pedal
        assertTrue(dt.onSustainPedal(0, atMs = 2500L)) // finalized at 500ms = 100%

        val s = dt.summary()
        assertEquals(2, s.sampleCount)
        assertEquals(1, s.goodCount)
        assertEquals(1, s.shortCount)
        assertEquals(70, s.avgHoldPercent)
        assertTrue(s.formatCompact().contains("Hold: 70%"))
    }
}
