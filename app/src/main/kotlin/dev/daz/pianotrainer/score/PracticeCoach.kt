package dev.daz.pianotrainer.score

import dev.daz.pianotrainer.midi.MidiConstants
import kotlin.math.abs

data class CoachDiagnosis(
    val title: String,
    val detail: String,
)

data class PracticePrescription(
    val loopRange: IntRange,
    val suggestedHand: PracticeHandFilter,
    val suggestedTempoPercent: Int,
    val reason: String,
) {
    val handLabel: String
        get() = when (suggestedHand) {
            PracticeHandFilter.BOTH -> "Both Hands"
            PracticeHandFilter.RIGHT -> "Right Hand"
            PracticeHandFilter.LEFT -> "Left Hand"
        }

    val barLabel: String
        get() = if (loopRange.first == loopRange.last) {
            "Bar ${loopRange.first}"
        } else {
            "Bars ${loopRange.first}–${loopRange.last}"
        }
}

data class CoachReport(
    val diagnoses: List<CoachDiagnosis>,
    val prescription: PracticePrescription?,
)

/**
 * Pure-Kotlin, offline, music-theory-aware Practice Coach.
 * Turns raw mistake/hesitation counts into root-cause diagnoses and a 1-tap Practice Prescription.
 */
object PracticeCoach {

    fun analyze(
        summary: TroubleSpotsSummary,
        keySignature: KeySigChange,
    ): CoachReport {
        if (summary.totalMisses == 0 && summary.transitions.isEmpty()) {
            return CoachReport(diagnoses = emptyList(), prescription = null)
        }

        val diagnoses = mutableListOf<CoachDiagnosis>()
        val keyLabel = ScoreRepository.formatKeySignature(keySignature.sharpsFlats, keySignature.isMinor)

        // 1. Key-signature / accidental slips (±1 semitone where expected pitch is altered).
        val accidentalSlips = summary.noteSubstitutions.filter { sub ->
            val diff = abs(sub.expectedPitch - sub.pressedPitch)
            diff == 1 && (MidiConstants.isBlackKey(sub.expectedPitch) || isAlteredByKeySig(sub.expectedPitch, keySignature.sharpsFlats))
        }
        val accidentalCount = accidentalSlips.sumOf { it.count }
        if (accidentalCount >= 2) {
            val example = accidentalSlips.first()
            diagnoses.add(
                CoachDiagnosis(
                    title = "Watch accidentals / key signature ($keyLabel)",
                    detail = "$accidentalCount misses were half-step slips (e.g. ${MidiConstants.noteName(example.pressedPitch)} instead of ${MidiConstants.noteName(example.expectedPitch)}).",
                ),
            )
        }

        // 2. Octave / clef reading slips (±12 semitones).
        val octaveCount = summary.noteSubstitutions
            .filter { val d = abs(it.expectedPitch - it.pressedPitch); d >= 12 && d % 12 == 0 }
            .sumOf { it.count }
        if (octaveCount >= 2) {
            diagnoses.add(
                CoachDiagnosis(
                    title = "Octave / register slips",
                    detail = "$octaveCount hits landed in the right note letter but the wrong octave. Double-check the clef and octave position.",
                ),
            )
        }

        // 3. Hand asymmetry (treble vs bass misses).
        val totalHandMisses = summary.trebleMisses + summary.bassMisses
        val suggestedHand = when {
            totalHandMisses >= 2 && summary.bassMisses.toDouble() / totalHandMisses >= 0.65 -> {
                diagnoses.add(
                    CoachDiagnosis(
                        title = "Left-hand / bass-clef focus",
                        detail = "${summary.bassMisses} of $totalHandMisses misses were below Middle C. Isolating Left Hand first will clean this up fastest.",
                    ),
                )
                PracticeHandFilter.LEFT
            }
            totalHandMisses >= 2 && summary.trebleMisses.toDouble() / totalHandMisses >= 0.65 -> {
                diagnoses.add(
                    CoachDiagnosis(
                        title = "Right-hand / treble-clef focus",
                        detail = "${summary.trebleMisses} of $totalHandMisses misses were in the treble register. Try isolating Right Hand briefly.",
                    ),
                )
                PracticeHandFilter.RIGHT
            }
            else -> PracticeHandFilter.BOTH
        }

        // 4. Ledger-line reading bias.
        val ledgerMisses = summary.noteSubstitutions.filter { sub ->
            val clef = if (sub.expectedPitch < 60) StaffClef.BASS else StaffClef.TREBLE
            val spelled = NotationMapper.spellPitch(sub.expectedPitch, keySignature.sharpsFlats)
            NotationMapper.ledgerLinePositions(spelled.diatonicIndex, clef).isNotEmpty()
        }.sumOf { it.count }
        if (ledgerMisses >= 2 && summary.totalMisses > 0 && ledgerMisses.toDouble() / summary.totalMisses >= 0.5) {
            diagnoses.add(
                CoachDiagnosis(
                    title = "Ledger-line reading",
                    detail = "$ledgerMisses of ${summary.totalMisses} misses were on notes outside the 5 staff lines.",
                ),
            )
        }

        // 5. Build one actionable Practice Prescription pointing at the top trouble spot.
        val topTransition = summary.transitions.firstOrNull()
        val topChord = summary.chordIssues.firstOrNull()
        val prescription = when {
            topTransition != null -> {
                val tempo = suggestTempo(topTransition.missCount, topTransition.avgHesitationMs)
                PracticePrescription(
                    loopRange = topTransition.loopRange,
                    suggestedHand = suggestedHand,
                    suggestedTempoPercent = tempo,
                    reason = buildString {
                        append(topTransition.label)
                        if (topTransition.missCount > 0) append(" · ${topTransition.missCount} misses")
                        if (topTransition.avgHesitationMs > 0L) append(" · avg %.1fs".format(topTransition.avgHesitationMs / 1000.0))
                    },
                )
            }
            topChord != null -> {
                val tempo = suggestTempo(topChord.missCount, topChord.avgHesitationMs)
                PracticePrescription(
                    loopRange = topChord.measureNumber..topChord.measureNumber,
                    suggestedHand = suggestedHand,
                    suggestedTempoPercent = tempo,
                    reason = "Chord focus in Bar ${topChord.measureNumber}",
                )
            }
            else -> null
        }

        return CoachReport(
            diagnoses = diagnoses.take(3),
            prescription = prescription,
        )
    }

    private fun suggestTempo(misses: Int, avgHesitationMs: Long): Int = when {
        misses >= 4 || avgHesitationMs >= 2500L -> 60
        misses >= 2 || avgHesitationMs >= 1500L -> 75
        else -> 85
    }

    private fun isAlteredByKeySig(midiPitch: Int, sharpsFlats: Int): Boolean {
        val spelled = NotationMapper.spellPitch(midiPitch, sharpsFlats)
        return spelled.accidental != 0
    }
}
