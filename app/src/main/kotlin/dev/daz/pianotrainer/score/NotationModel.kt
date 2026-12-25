package dev.daz.pianotrainer.score

/**
 * Which staff a note renders on.
 */
enum class StaffClef {
    TREBLE,
    BASS,
}

/**
 * Visual feedback state for a rendered note during practice.
 */
enum class NoteFeedbackState {
    UPCOMING,
    EXPECTED,
    CORRECT,
    COMPLETED,
}

/**
 * Spelled diatonic position for drawing a notehead on a staff.
 * @param diatonicIndex C0 = 0, D0 = 1, ..., C4 = 28, E4 = 30, G2 = 18
 * @param accidental -1 = flat, 0 = natural, +1 = sharp (shown only when differing from key sig)
 */
data class SpelledPitch(
    val diatonicIndex: Int,
    val accidental: Int,
    val showAccidental: Boolean,
)

/**
 * A single note placed on the grand staff at a specific quantized position.
 */
data class StaffNote(
    val event: NoteEvent,
    val hand: HandAssignment,
    val clef: StaffClef,
    val spelled: SpelledPitch,
)

/**
 * A vertical slice of notes that should be played simultaneously (single note or chord).
 */
data class PracticeStep(
    val index: Int,
    val startTick: Long,
    val measureNumber: Int,
    val beatInMeasure: Double,
    val notes: List<StaffNote>,
) {
    val pitches: Set<Int> get() = notes.map { it.event.pitch }.toSet()
}

data class MeasureInfo(
    val number: Int,
    val startTick: Long,
    val lengthTicks: Long,
    val timeSig: TimeSigChange,
)

/**
 * Rhythmic visual category inferred from duration relative to ticks-per-quarter-note (TPQN).
 */
enum class NoteVisualDuration {
    WHOLE,
    HALF,
    QUARTER,
    EIGHTH,
    SIXTEENTH,
}

data class NoteVisualShape(
    val duration: NoteVisualDuration,
    val dotted: Boolean,
) {
    val isHollow: Boolean
        get() = duration == NoteVisualDuration.WHOLE || duration == NoteVisualDuration.HALF

    val hasStem: Boolean
        get() = duration != NoteVisualDuration.WHOLE

    val flagCount: Int
        get() = when (duration) {
            NoteVisualDuration.EIGHTH -> 1
            NoteVisualDuration.SIXTEENTH -> 2
            else -> 0
        }
}

object NoteDurationClassifier {
    fun classify(durationTicks: Long, ticksPerQuarter: Int): NoteVisualShape {
        val tpq = ticksPerQuarter.coerceAtLeast(1).toDouble()
        val beats = durationTicks.coerceAtLeast(1L).toDouble() / tpq
        return when {
            beats >= 3.5 -> NoteVisualShape(NoteVisualDuration.WHOLE, dotted = false)
            beats >= 2.6 -> NoteVisualShape(NoteVisualDuration.HALF, dotted = true)
            beats >= 1.7 -> NoteVisualShape(NoteVisualDuration.HALF, dotted = false)
            beats >= 1.3 -> NoteVisualShape(NoteVisualDuration.QUARTER, dotted = true)
            beats >= 0.72 -> NoteVisualShape(NoteVisualDuration.QUARTER, dotted = false)
            beats >= 0.36 -> NoteVisualShape(NoteVisualDuration.EIGHTH, dotted = false)
            else -> NoteVisualShape(NoteVisualDuration.SIXTEENTH, dotted = false)
        }
    }
}

data class PreparedScore(
    val score: Score,
    val steps: List<PracticeStep>,
    val measures: List<MeasureInfo>,
)

object NotationMapper {
    // Chromatic pitch class (0..11) -> (diatonic offset 0..6, accidental -1/0/+1) for sharp keys.
    private val SHARP_MAP = arrayOf(
        0 to 0,  // C
        0 to 1,  // C#
        1 to 0,  // D
        1 to 1,  // D#
        2 to 0,  // E
        3 to 0,  // F
        3 to 1,  // F#
        4 to 0,  // G
        4 to 1,  // G#
        5 to 0,  // A
        5 to 1,  // A#
        6 to 0,  // B
    )

    // Chromatic pitch class (0..11) -> (diatonic offset 0..6, accidental -1/0/+1) for flat keys.
    private val FLAT_MAP = arrayOf(
        0 to 0,  // C
        1 to -1, // Db
        1 to 0,  // D
        2 to -1, // Eb
        2 to 0,  // E
        3 to 0,  // F
        4 to -1, // Gb
        4 to 0,  // G
        5 to -1, // Ab
        5 to 0,  // A
        6 to -1, // Bb
        6 to 0,  // B
    )

    // Order of sharps/flats in key signatures (diatonic offsets: C=0..B=6).
    private val SHARP_ORDER = intArrayOf(3, 0, 4, 1, 5, 2, 6) // F C G D A E B
    private val FLAT_ORDER = intArrayOf(6, 2, 5, 1, 4, 0, 3)  // B E A D G C F

    // Reference bottom line of each 5-line staff:
    const val TREBLE_BOTTOM_LINE = 30 // E4
    const val TREBLE_TOP_LINE = 38    // F5
    const val BASS_BOTTOM_LINE = 18   // G2
    const val BASS_TOP_LINE = 26      // A3

    fun spellPitch(midiPitch: Int, sharpsFlats: Int): SpelledPitch {
        val clamped = midiPitch.coerceIn(0, 127)
        val octave = (clamped / 12) - 1
        val pc = clamped % 12
        val map = if (sharpsFlats < 0) FLAT_MAP else SHARP_MAP
        val (diatonicOffset, accidental) = map[pc]
        val diatonicIndex = octave * 7 + diatonicOffset
        val keyAccidental = keySignatureAccidental(diatonicOffset, sharpsFlats)
        return SpelledPitch(
            diatonicIndex = diatonicIndex,
            accidental = accidental,
            showAccidental = accidental != keyAccidental,
        )
    }

    /**
     * Returns the accidental implied by the key signature for a given diatonic letter (C=0..B=6).
     */
    fun keySignatureAccidental(diatonicOffset: Int, sharpsFlats: Int): Int = when {
        sharpsFlats > 0 -> {
            val count = sharpsFlats.coerceAtMost(7)
            if ((0 until count).any { SHARP_ORDER[it] == diatonicOffset }) 1 else 0
        }
        sharpsFlats < 0 -> {
            val count = (-sharpsFlats).coerceAtMost(7)
            if ((0 until count).any { FLAT_ORDER[it] == diatonicOffset }) -1 else 0
        }
        else -> 0
    }

    /**
     * Returns diatonic indices (for drawing key signature glyphs on treble or bass staff).
     */
    fun keySignaturePositions(sharpsFlats: Int, clef: StaffClef): List<Int> {
        if (sharpsFlats == 0) return emptyList()
        return if (sharpsFlats > 0) {
            val base = if (clef == StaffClef.TREBLE) {
                intArrayOf(38, 35, 39, 36, 33, 37, 34) // F5 C5 G5 D5 A4 E5 B4
            } else {
                intArrayOf(24, 21, 25, 22, 19, 23, 20) // F3 C3 G3 D3 A2 E3 B2
            }
            base.take(sharpsFlats.coerceAtMost(7))
        } else {
            val base = if (clef == StaffClef.TREBLE) {
                intArrayOf(34, 37, 33, 36, 32, 35, 31) // B4 E5 A4 D5 G4 C5 F4
            } else {
                intArrayOf(20, 23, 19, 22, 18, 21, 17) // B2 E3 A2 D3 G2 C3 F2
            }
            base.take((-sharpsFlats).coerceAtMost(7))
        }
    }

    /**
     * Returns diatonic indices where ledger lines must be drawn for a notehead on the given clef.
     */
    fun ledgerLinePositions(diatonicIndex: Int, clef: StaffClef): List<Int> {
        val bottom = if (clef == StaffClef.TREBLE) TREBLE_BOTTOM_LINE else BASS_BOTTOM_LINE
        val top = if (clef == StaffClef.TREBLE) TREBLE_TOP_LINE else BASS_TOP_LINE
        val lines = mutableListOf<Int>()
        if (diatonicIndex <= bottom - 2) {
            var pos = bottom - 2
            while (pos >= diatonicIndex) {
                lines.add(pos)
                pos -= 2
            }
        } else if (diatonicIndex >= top + 2) {
            var pos = top + 2
            while (pos <= diatonicIndex) {
                lines.add(pos)
                pos += 2
            }
        }
        return lines
    }

    fun prepare(
        score: Score,
        handAssignments: Map<Int, HandAssignment> = emptyMap(),
        splitPoint: Int = 60, // C4
        quantizeTicks: Long = (score.ticksPerQuarter / 16L).coerceAtLeast(1L),
    ): PreparedScore {
        val tpq = score.ticksPerQuarter.coerceAtLeast(1)
        val rawNotes = mutableListOf<Pair<NoteEvent, HandAssignment>>()

        for (part in score.parts) {
            val assigned = handAssignments[part.trackIndex] ?: part.defaultHand
            if (assigned == HandAssignment.MUTE) continue
            for (note in part.notes) {
                val effectiveHand = if (assigned == HandAssignment.BOTH) {
                    if (note.pitch >= splitPoint) HandAssignment.RIGHT else HandAssignment.LEFT
                } else {
                    assigned
                }
                rawNotes.add(note to effectiveHand)
            }
        }

        val measures = buildMeasures(score, tpq)
        val grouped = rawNotes
            .groupBy { (note, _) ->
                // Group near-simultaneous notes into one chord step.
                (note.startTick / quantizeTicks) * quantizeTicks
            }
            .toSortedMap()

        val steps = grouped.entries.mapIndexed { index, (tick, notesAtTick) ->
            val keySig = score.keySignatures.lastOrNull { it.tick <= tick } ?: score.initialKeySignature
            val measure = measures.lastOrNull { it.startTick <= tick } ?: measures.first()
            val beatLength = tpq.toDouble() * (4.0 / measure.timeSig.denominator.coerceAtLeast(1))
            val beatInMeasure = ((tick - measure.startTick).toDouble() / beatLength) + 1.0

            val staffNotes = notesAtTick
                .sortedBy { it.first.pitch }
                .map { (event, hand) ->
                    val clef = if (hand == HandAssignment.LEFT) StaffClef.BASS else StaffClef.TREBLE
                    StaffNote(
                        event = event,
                        hand = hand,
                        clef = clef,
                        spelled = spellPitch(event.pitch, keySig.sharpsFlats),
                    )
                }

            PracticeStep(
                index = index,
                startTick = tick,
                measureNumber = measure.number,
                beatInMeasure = beatInMeasure,
                notes = staffNotes,
            )
        }

        return PreparedScore(score = score, steps = steps, measures = measures)
    }

    private fun buildMeasures(score: Score, tpq: Int): List<MeasureInfo> {
        val timeSigs = score.timeSignatures.sortedBy { it.tick }
            .ifEmpty { listOf(TimeSigChange(0L, 4, 4)) }
        val total = maxOf(score.totalTicks, tpq.toLong() * 4L)
        val result = mutableListOf<MeasureInfo>()

        var tick = 0L
        var number = 1
        while (tick <= total) {
            val ts = timeSigs.lastOrNull { it.tick <= tick } ?: timeSigs.first()
            val length = ((tpq.toLong() * 4L * ts.numerator.toLong()) / ts.denominator.coerceAtLeast(1).toLong())
                .coerceAtLeast(tpq.toLong())
            result.add(MeasureInfo(number = number, startTick = tick, lengthTicks = length, timeSig = ts))
            tick += length
            number++
            if (number > 2000) break // Safety guard against malformed files
        }
        return result
    }
}
