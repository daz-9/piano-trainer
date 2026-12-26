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

data class DurationSummary(
    val sampleCount: Int = 0,
    val avgHoldPercent: Int = 0,
    val shortCount: Int = 0,
    val goodCount: Int = 0,
    val longCount: Int = 0,
    val lastHoldPercent: Int = 0,
) {
    fun formatCompact(): String {
        if (sampleCount == 0) return "Hold: —"
        val verdict = when {
            lastHoldPercent < 65 -> "short"
            lastHoldPercent > 135 -> "long"
            else -> "ok"
        }
        return "Hold: $avgHoldPercent% · $verdict ($goodCount ok / $shortCount short)"
    }
}

/**
 * Pure-Kotlin note-duration tracker respecting CC 64 sustain pedal.
 * Notes released while sustain >= 64 continue sounding until the pedal lifts.
 */
class DurationTracker(
    private val minGoodRatio: Double = 0.65,
    private val maxGoodRatio: Double = 1.35,
) {
    private data class ActiveHold(
        val startedAtMs: Long,
        val expectedDurationMs: Double,
        var keyReleased: Boolean = false,
    )

    private val active = HashMap<Int, ActiveHold>()
    private var pedalDown: Boolean = false
    private var totalPercent: Long = 0L
    private var sampleCount: Int = 0
    private var shortCount: Int = 0
    private var goodCount: Int = 0
    private var longCount: Int = 0
    private var lastHoldPercent: Int = 0

    fun onNoteOn(pitch: Int, atMs: Long, expectedDurationMs: Double) {
        if (expectedDurationMs < 60.0) return
        // Re-striking a sustaining note finalizes the previous hold first.
        active.remove(pitch)?.let { finalizeHold(it, atMs) }
        active[pitch] = ActiveHold(startedAtMs = atMs, expectedDurationMs = expectedDurationMs)
    }

    fun onNoteOff(pitch: Int, atMs: Long): Boolean {
        val hold = active[pitch] ?: return false
        if (pedalDown) {
            hold.keyReleased = true
            return false
        }
        active.remove(pitch)
        return finalizeHold(hold, atMs)
    }

    fun onSustainPedal(value: Int, atMs: Long): Boolean {
        val nowDown = value >= 64
        if (pedalDown && !nowDown) {
            pedalDown = false
            var recorded = false
            val iter = active.entries.iterator()
            while (iter.hasNext()) {
                val entry = iter.next()
                if (entry.value.keyReleased) {
                    if (finalizeHold(entry.value, atMs)) recorded = true
                    iter.remove()
                }
            }
            return recorded
        }
        pedalDown = nowDown
        return false
    }

    private fun finalizeHold(hold: ActiveHold, endAtMs: Long): Boolean {
        val actualMs = (endAtMs - hold.startedAtMs).coerceAtLeast(1L).toDouble()
        val ratio = actualMs / hold.expectedDurationMs
        if (ratio > 4.0) return false // Ignore pauses / forgotten held keys
        val pct = (ratio * 100.0).toInt().coerceIn(1, 300)
        totalPercent += pct
        sampleCount++
        lastHoldPercent = pct
        when {
            ratio < minGoodRatio -> shortCount++
            ratio > maxGoodRatio -> longCount++
            else -> goodCount++
        }
        return true
    }

    fun summary(): DurationSummary = DurationSummary(
        sampleCount = sampleCount,
        avgHoldPercent = if (sampleCount == 0) 0 else (totalPercent / sampleCount).toInt(),
        shortCount = shortCount,
        goodCount = goodCount,
        longCount = longCount,
        lastHoldPercent = lastHoldPercent,
    )

    fun reset() {
        active.clear()
        pedalDown = false
        totalPercent = 0L
        sampleCount = 0
        shortCount = 0
        goodCount = 0
        longCount = 0
        lastHoldPercent = 0
    }
}
