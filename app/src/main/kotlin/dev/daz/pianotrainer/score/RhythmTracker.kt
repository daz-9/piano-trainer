package dev.daz.pianotrainer.score

import kotlin.math.abs

data class RhythmSummary(
    val sampleCount: Int = 0,
    val avgDeltaMs: Int = 0,
    val earlyCount: Int = 0,
    val onTimeCount: Int = 0,
    val lateCount: Int = 0,
) {
    fun formatCompact(): String {
        if (sampleCount == 0) return "Timing: —"
        val sign = if (avgDeltaMs > 0) "+" else ""
        return "Timing: ${sign}${avgDeltaMs} ms · $onTimeCount ok / $earlyCount early / $lateCount late"
    }
}

/**
 * Pure-Kotlin tempo-mode rhythm accuracy tracker (non-gamified: plain millisecond readout).
 * Compares each expected NoteOn against the guided playhead's step start timestamp.
 */
class RhythmTracker(
    private val onTimeWindowMs: Long = 85L,
    private val maxAcceptedDeltaMs: Long = 600L,
) {
    private var totalDeltaMs: Long = 0L
    private var sampleCount: Int = 0
    private var earlyCount: Int = 0
    private var onTimeCount: Int = 0
    private var lateCount: Int = 0

    fun recordHit(hitAtMs: Long, expectedAtMs: Long): Boolean {
        val delta = hitAtMs - expectedAtMs
        if (abs(delta) > maxAcceptedDeltaMs) return false
        totalDeltaMs += delta
        sampleCount++
        when {
            abs(delta) <= onTimeWindowMs -> onTimeCount++
            delta < 0L -> earlyCount++
            else -> lateCount++
        }
        return true
    }

    fun summary(): RhythmSummary {
        val avg = if (sampleCount == 0) 0 else (totalDeltaMs / sampleCount).toInt()
        return RhythmSummary(
            sampleCount = sampleCount,
            avgDeltaMs = avg,
            earlyCount = earlyCount,
            onTimeCount = onTimeCount,
            lateCount = lateCount,
        )
    }

    fun reset() {
        totalDeltaMs = 0L
        sampleCount = 0
        earlyCount = 0
        onTimeCount = 0
        lateCount = 0
    }
}
