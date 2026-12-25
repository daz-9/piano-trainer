package dev.daz.pianotrainer.score

import dev.daz.pianotrainer.midi.MidiConstants
import kotlin.math.abs

/**
 * Pure-Kotlin cost-based piano fingering heuristic (dynamic programming) used as a fallback
 * when a score (e.g. a .mid file) does not include engraved MusicXML <fingering> tags.
 *
 * Never overwrites explicit fingerings already present on a NoteEvent.
 */
object AutoFingering {

    fun applyIfMissing(score: Score): Score {
        val updatedParts = score.parts.map { part ->
            if (part.isPercussion || part.notes.isEmpty()) return@map part
            val isLeft = part.defaultHand == HandAssignment.LEFT
            val filled = assignForNotes(part.notes, isLeftHand = isLeft)
            part.copy(notes = filled)
        }
        return score.copy(parts = updatedParts)
    }

    /**
     * Computes a purely visual fingering lookup keyed by (trackIndex, startTick, pitch)
     * so toggling auto-fingering never has to rebuild NotationMapper or PracticeEngine.
     */
    fun overlayFor(score: Score): Map<Triple<Int, Long, Int>, Int> {
        val map = HashMap<Triple<Int, Long, Int>, Int>()
        for (part in score.parts) {
            if (part.isPercussion || part.notes.isEmpty()) continue
            val isLeft = part.defaultHand == HandAssignment.LEFT
            val filled = assignForNotes(part.notes, isLeftHand = isLeft)
            for (note in filled) {
                val f = note.fingering ?: continue
                map[Triple(note.trackIndex, note.startTick, note.pitch)] = f
            }
        }
        return map
    }

    fun assignForNotes(
        notes: List<NoteEvent>,
        isLeftHand: Boolean,
    ): List<NoteEvent> {
        if (notes.isEmpty()) return notes
        // Fast path: if every note already has explicit fingering, leave untouched.
        if (notes.all { it.fingering != null }) return notes

        val n = notes.size
        val dp = Array(n) { DoubleArray(6) { Double.POSITIVE_INFINITY } }
        val prev = Array(n) { IntArray(6) { -1 } }

        // Initialize first note.
        for (f in 1..5) {
            val fixed = notes[0].fingering
            if (fixed != null && fixed != f) continue
            dp[0][f] = singleNoteCost(notes[0].pitch, f)
        }

        // Fill DP table.
        for (i in 1 until n) {
            val cur = notes[i]
            val prevNote = notes[i - 1]
            val fixed = cur.fingering
            for (fCur in 1..5) {
                if (fixed != null && fixed != fCur) continue
                val baseCost = singleNoteCost(cur.pitch, fCur)
                var best = Double.POSITIVE_INFINITY
                var bestPrev = -1
                for (fPrev in 1..5) {
                    if (dp[i - 1][fPrev].isInfinite()) continue
                    val trans = transitionCost(prevNote.pitch, fPrev, cur.pitch, fCur, isLeftHand)
                    val total = dp[i - 1][fPrev] + trans + baseCost
                    if (total < best) {
                        best = total
                        bestPrev = fPrev
                    }
                }
                dp[i][fCur] = best
                prev[i][fCur] = bestPrev
            }
        }

        // Backtrack best path.
        var bestLast = 1
        var bestScore = Double.POSITIVE_INFINITY
        for (f in 1..5) {
            if (dp[n - 1][f] < bestScore) {
                bestScore = dp[n - 1][f]
                bestLast = f
            }
        }

        val chosen = IntArray(n)
        var curF = bestLast
        for (i in n - 1 downTo 0) {
            chosen[i] = curF
            curF = prev[i][curF].takeIf { it in 1..5 } ?: 3
        }

        return notes.mapIndexed { idx, note ->
            if (note.fingering != null) note else note.copy(fingering = chosen[idx])
        }
    }

    private fun singleNoteCost(pitch: Int, finger: Int): Double {
        var cost = 0.0
        // Mildly prefer avoiding thumb/pinky on black keys in isolation.
        if (MidiConstants.isBlackKey(pitch) && (finger == 1 || finger == 5)) {
            cost += 1.6
        }
        return cost
    }

    private fun transitionCost(
        prevPitch: Int,
        prevFinger: Int,
        curPitch: Int,
        curFinger: Int,
        isLeftHand: Boolean,
    ): Double {
        val pitchDelta = curPitch - prevPitch
        if (pitchDelta == 0) {
            // Repeated note: gentle preference for either keeping finger or clean alternation.
            return if (prevFinger == curFinger) 0.4 else 0.9
        }

        // For right hand, ascending pitch prefers increasing finger number (1 -> 5).
        // For left hand, ascending pitch prefers decreasing finger number (5 -> 1).
        val fingerDelta = if (isLeftHand) prevFinger - curFinger else curFinger - prevFinger
        val absPitch = abs(pitchDelta)

        // Expected semitone span per finger step (~2 semitones comfortably).
        val sameDirection = (pitchDelta > 0 && fingerDelta > 0) || (pitchDelta < 0 && fingerDelta < 0)
        return when {
            fingerDelta == 0 -> absPitch * 1.4 + 3.0 // Sliding same finger to new note is awkward.
            !sameDirection -> {
                // Allow natural thumb tuck/cross over only when small step.
                val usesThumb = prevFinger == 1 || curFinger == 1
                if (usesThumb && absPitch <= 4) 1.5 else 6.0 + absPitch * 0.8
            }
            else -> {
                val expectedSpan = abs(fingerDelta) * 2.0
                val stretch = abs(absPitch - expectedSpan)
                stretch * 0.8 + if (absPitch > 10 && !sameDirection) 4.0 else 0.0
            }
        }
    }
}
