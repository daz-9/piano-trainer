package dev.daz.pianotrainer.score

import dev.daz.pianotrainer.midi.MidiConstants

data class NoteSubstitution(
    val expectedPitch: Int,
    val pressedPitch: Int,
    val count: Int,
) {
    val label: String
        get() = "Expected ${MidiConstants.noteName(expectedPitch)} → pressed ${MidiConstants.noteName(pressedPitch)}"
}

data class TransitionInsight(
    val fromMeasure: Int,
    val toMeasure: Int,
    val missCount: Int,
    val avgHesitationMs: Long,
    val sampleCount: Int,
) {
    val loopRange: IntRange
        get() = minOf(fromMeasure, toMeasure)..maxOf(fromMeasure, toMeasure)

    val label: String
        get() = if (fromMeasure == toMeasure) {
            "Within Bar $toMeasure"
        } else {
            "Bar $fromMeasure → Bar $toMeasure"
        }
}

data class ChordInsight(
    val measureNumber: Int,
    val pitches: Set<Int>,
    val missCount: Int,
    val avgHesitationMs: Long,
) {
    val label: String
        get() = "Bar $measureNumber · ${pitches.sorted().joinToString(" ") { MidiConstants.noteName(it) }}"
}

data class TroubleSpotsSummary(
    val totalStepsCompleted: Int,
    val totalMisses: Int,
    val trebleMisses: Int,
    val bassMisses: Int,
    val noteSubstitutions: List<NoteSubstitution>,
    val transitions: List<TransitionInsight>,
    val chordIssues: List<ChordInsight>,
) {
    val isEmpty: Boolean
        get() = noteSubstitutions.isEmpty() && transitions.isEmpty() && chordIssues.isEmpty()
}

/**
 * Pure-Kotlin, on-device, non-gamified tracker that identifies recurring practice deficiencies:
 * - Specific note substitutions (expected vs wrong pressed pitch)
 * - Simultaneous note / chord trouble spots
 * - Bar-to-bar transition hesitation and misses
 *
 * Filters out pauses longer than MAX_HESITATION_MS (10s) so reading breaks don't skew averages.
 */
class PracticeInsightsTracker(
    private val maxHesitationMs: Long = 10_000L,
) {
    private data class TransitionStats(
        var misses: Int = 0,
        var totalMs: Long = 0L,
        var timedSamples: Int = 0,
    )

    private data class ChordStats(
        val measureNumber: Int,
        val pitches: Set<Int>,
        var misses: Int = 0,
        var totalMs: Long = 0L,
        var timedSamples: Int = 0,
    )

    data class PersistedTransition(
        val misses: Int,
        val totalMs: Long,
        val timedSamples: Int,
    )

    data class PersistedInsights(
        val totalStepsCompleted: Int,
        val totalMisses: Int,
        val trebleMisses: Int,
        val bassMisses: Int,
        val substitutions: Map<Pair<Int, Int>, Int>,
        val transitions: Map<Pair<Int, Int>, PersistedTransition>,
    )

    fun exportState(): PersistedInsights = PersistedInsights(
        totalStepsCompleted = totalStepsCompleted,
        totalMisses = totalMisses,
        trebleMisses = trebleMisses,
        bassMisses = bassMisses,
        substitutions = HashMap(substitutions),
        transitions = transitions.mapValues { (_, v) ->
            PersistedTransition(v.misses, v.totalMs, v.timedSamples)
        },
    )

    fun importState(
        totalSteps: Int,
        totalMisses: Int,
        trebleMisses: Int,
        bassMisses: Int,
        substitutions: Map<Pair<Int, Int>, Int>,
        transitions: Map<Pair<Int, Int>, PersistedTransition>,
    ) {
        this.totalStepsCompleted = totalSteps
        this.totalMisses = totalMisses
        this.trebleMisses = trebleMisses
        this.bassMisses = bassMisses
        this.substitutions.clear()
        this.substitutions.putAll(substitutions)
        this.transitions.clear()
        for ((k, v) in transitions) {
            this.transitions[k] = TransitionStats(v.misses, v.totalMs, v.timedSamples)
        }
    }

    private var totalStepsCompleted = 0
    private var totalMisses = 0
    private var trebleMisses = 0
    private var bassMisses = 0
    private val substitutions = HashMap<Pair<Int, Int>, Int>() // (expected, pressed) -> count
    private val transitions = HashMap<Pair<Int, Int>, TransitionStats>() // (fromBar, toBar) -> stats
    private val chords = HashMap<Pair<Int, Set<Int>>, ChordStats>()

    fun clear() {
        totalStepsCompleted = 0
        totalMisses = 0
        trebleMisses = 0
        bassMisses = 0
        substitutions.clear()
        transitions.clear()
        chords.clear()
    }

    fun recordWrongNote(
        expectedPitches: Set<Int>,
        wrongPitch: Int,
        fromMeasure: Int?,
        toMeasure: Int,
    ) {
        if (expectedPitches.isEmpty()) return
        totalMisses++

        // Attribute substitution to the closest expected pitch (most natural fingering/reading error).
        val closestExpected = expectedPitches.minByOrNull { kotlin.math.abs(it - wrongPitch) }
        if (closestExpected != null) {
            val key = closestExpected to wrongPitch
            substitutions[key] = (substitutions[key] ?: 0) + 1
            if (closestExpected < 60) bassMisses++ else trebleMisses++
        }

        val tKey = (fromMeasure ?: toMeasure) to toMeasure
        transitions.getOrPut(tKey) { TransitionStats() }.misses++

        if (expectedPitches.size >= 2) {
            val cKey = toMeasure to expectedPitches
            chords.getOrPut(cKey) { ChordStats(toMeasure, expectedPitches) }.misses++
        }
    }

    fun recordStepCompleted(
        expectedPitches: Set<Int>,
        fromMeasure: Int?,
        toMeasure: Int,
        elapsedMs: Long,
    ) {
        totalStepsCompleted++
        val validTiming = fromMeasure != null && elapsedMs in 1..maxHesitationMs

        if (validTiming) {
            val tKey = fromMeasure to toMeasure
            val tStats = transitions.getOrPut(tKey) { TransitionStats() }
            tStats.totalMs += elapsedMs
            tStats.timedSamples++
        }

        if (expectedPitches.size >= 2 && validTiming) {
            val cKey = toMeasure to expectedPitches
            val cStats = chords.getOrPut(cKey) { ChordStats(toMeasure, expectedPitches) }
            cStats.totalMs += elapsedMs
            cStats.timedSamples++
        }
    }

    fun summary(limit: Int = 5): TroubleSpotsSummary {
        val topSubs = substitutions.entries
            .sortedByDescending { it.value }
            .take(limit)
            .map { (pair, count) -> NoteSubstitution(pair.first, pair.second, count) }

        val topTransitions = transitions.entries
            .filter { (_, stats) -> stats.misses > 0 || (stats.timedSamples > 0 && (stats.totalMs / stats.timedSamples) >= 900L) }
            .sortedWith(
                compareByDescending<Map.Entry<Pair<Int, Int>, TransitionStats>> { it.value.misses }
                    .thenByDescending { if (it.value.timedSamples > 0) it.value.totalMs / it.value.timedSamples else 0L },
            )
            .take(limit)
            .map { (pair, stats) ->
                TransitionInsight(
                    fromMeasure = pair.first,
                    toMeasure = pair.second,
                    missCount = stats.misses,
                    avgHesitationMs = if (stats.timedSamples > 0) stats.totalMs / stats.timedSamples else 0L,
                    sampleCount = stats.timedSamples,
                )
            }

        val topChords = chords.values
            .filter { it.misses > 0 || (it.timedSamples > 0 && (it.totalMs / it.timedSamples) >= 900L) }
            .sortedWith(
                compareByDescending<ChordStats> { it.misses }
                    .thenByDescending { if (it.timedSamples > 0) it.totalMs / it.timedSamples else 0L },
            )
            .take(limit)
            .map { cs ->
                ChordInsight(
                    measureNumber = cs.measureNumber,
                    pitches = cs.pitches,
                    missCount = cs.misses,
                    avgHesitationMs = if (cs.timedSamples > 0) cs.totalMs / cs.timedSamples else 0L,
                )
            }

        return TroubleSpotsSummary(
            totalStepsCompleted = totalStepsCompleted,
            totalMisses = totalMisses,
            trebleMisses = trebleMisses,
            bassMisses = bassMisses,
            noteSubstitutions = topSubs,
            transitions = topTransitions,
            chordIssues = topChords,
        )
    }
}
