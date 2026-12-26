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
    val triplet: Boolean = false,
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
            beats >= 0.60 -> NoteVisualShape(NoteVisualDuration.QUARTER, dotted = false, triplet = true)
            beats >= 0.39 -> NoteVisualShape(NoteVisualDuration.EIGHTH, dotted = false)
            beats >= 0.28 -> NoteVisualShape(NoteVisualDuration.EIGHTH, dotted = false, triplet = true)
            else -> NoteVisualShape(NoteVisualDuration.SIXTEENTH, dotted = false)
        }
    }
}

data class PreparedScore(
    val score: Score,
    val steps: List<PracticeStep>,
    val measures: List<MeasureInfo>,
)

/**
 * A planned rest glyph on one staff (treble or bass) at a specific tick within a measure.
 */
data class StaffRest(
    val startTick: Long,
    val durationTicks: Long,
    val duration: NoteVisualDuration,
    val dotted: Boolean = false,
    val isWholeMeasure: Boolean = false,
)

/**
 * Computes accurate per-staff rests for a single measure by finding uncovered rhythmic gaps
 * after snapping playback gate durations (e.g. MuseScore's ~95% note length) to the notation grid.
 */
object MeasureRestPlanner {
    /**
     * Snaps a raw note duration up to the nearest standard rhythmic value when it's within
     * typical MIDI playback articulation shortening (82%..100% of a standard value).
     */
    fun snapGateDuration(durationTicks: Long, tpq: Int): Long {
        val t = tpq.coerceAtLeast(1).toDouble()
        val standardBeats = doubleArrayOf(4.0, 3.0, 2.0, 1.5, 1.0, 0.75, 0.5, 0.25)
        val beats = durationTicks.coerceAtLeast(1L).toDouble() / t
        for (std in standardBeats) {
            if (beats >= std * 0.82 && beats <= std * 1.06) {
                return (std * t).toLong().coerceAtLeast(1L)
            }
        }
        return durationTicks.coerceAtLeast(1L)
    }

    fun planForMeasure(
        measure: MeasureInfo,
        measureSteps: List<PracticeStep>,
        clef: StaffClef,
        tpq: Int,
    ): List<StaffRest> {
        val mStart = measure.startTick
        val mEnd = mStart + measure.lengthTicks
        val minGap = (tpq / 6L).coerceAtLeast(1L) // Ignore tiny articulation gaps (< ~1/6 beat)

        val intervals = mutableListOf<Pair<Long, Long>>()
        for (step in measureSteps) {
            for (note in step.notes) {
                if (note.clef != clef) continue
                val s = step.startTick.coerceIn(mStart, mEnd)
                val snappedDur = snapGateDuration(note.event.durationTicks, tpq)
                val e = (step.startTick + snappedDur).coerceIn(s, mEnd)
                if (e > s) intervals.add(s to e)
            }
        }

        if (intervals.isEmpty()) {
            return listOf(
                StaffRest(
                    startTick = mStart,
                    durationTicks = measure.lengthTicks,
                    duration = NoteVisualDuration.WHOLE,
                    isWholeMeasure = true,
                ),
            )
        }

        // Merge overlapping/adjacent note intervals (within minGap tolerance).
        intervals.sortBy { it.first }
        val merged = mutableListOf<Pair<Long, Long>>()
        for ((s, e) in intervals) {
            val prev = merged.lastOrNull()
            if (prev != null && s <= prev.second + minGap) {
                merged[merged.lastIndex] = prev.first to maxOf(prev.second, e)
            } else {
                merged.add(s to e)
            }
        }

        val rests = mutableListOf<StaffRest>()
        var cursor = mStart
        for ((s, e) in merged) {
            if (s - cursor >= minGap) {
                emitSplitRests(cursor, s, mStart, tpq, minGap, rests)
            }
            if (e > cursor) cursor = e
        }
        if (mEnd - cursor >= minGap) {
            emitSplitRests(cursor, mEnd, mStart, tpq, minGap, rests)
        }
        return rests
    }

    private fun emitSplitRests(
        gapStart: Long,
        gapEnd: Long,
        measureStart: Long,
        tpq: Int,
        minGap: Long,
        out: MutableList<StaffRest>,
    ) {
        val t = tpq.toLong().coerceAtLeast(1L)
        // Candidate rest durations in ticks (largest first).
        val candidates = listOf(
            Triple(t * 4L, NoteVisualDuration.WHOLE, false),
            Triple(t * 3L, NoteVisualDuration.HALF, true),
            Triple(t * 2L, NoteVisualDuration.HALF, false),
            Triple((t * 3L) / 2L, NoteVisualDuration.QUARTER, true),
            Triple(t, NoteVisualDuration.QUARTER, false),
            Triple(t / 2L, NoteVisualDuration.EIGHTH, false),
            Triple(t / 4L, NoteVisualDuration.SIXTEENTH, false),
        )

        var pos = gapStart
        var safety = 0
        while (gapEnd - pos >= minGap && safety++ < 16) {
            val rem = gapEnd - pos
            val offsetInMeasure = pos - measureStart
            val onBeatBoundary = (offsetInMeasure % t) < minGap || (t - (offsetInMeasure % t)) < minGap

            // Pick the largest standard rest that fits; if starting off-beat (e.g. +0.5),
            // prefer completing the current beat first with an eighth/sixteenth rest.
            val chosen = candidates.firstOrNull { (dur, _, dotted) ->
                val fits = dur <= rem + minGap
                if (!fits) return@firstOrNull false
                if (!onBeatBoundary && dur >= t) return@firstOrNull false
                if (dotted && !onBeatBoundary) return@firstOrNull false
                true
            } ?: candidates.last()

            val actualDur = minOf(chosen.first, rem).coerceAtLeast(1L)
            out.add(
                StaffRest(
                    startTick = pos,
                    durationTicks = actualDur,
                    duration = chosen.second,
                    dotted = chosen.third,
                ),
            )
            pos += chosen.first
        }
    }
}

/**
 * Pure vertical spacing geometry (in staff-space units) for one grand-staff system.
 * Expands automatically when a system has high/low ledger lines or cross-staff notes so
 * nothing is ever clipped off the Canvas or collides with the opposite staff.
 */
data class SystemVerticalLayout(
    val topHeadroomSp: Float,
    val interStaffGapSp: Float,
    val bottomHeadroomSp: Float,
) {
    /** Total system height in staff spaces (includes 4 spaces for treble + 4 for bass). */
    val totalHeightSp: Float get() = topHeadroomSp + 4f + interStaffGapSp + 4f + bottomHeadroomSp

    companion object {
        private const val MIN_TOP_SP = 3.0f
        private const val MIN_MID_SP = 4.6f
        private const val MIN_BOTTOM_SP = 3.0f

        fun compute(
            systemSteps: List<PracticeStep>,
            octavaByMeasure: Map<Pair<Int, StaffClef>, Int> = emptyMap(),
        ): SystemVerticalLayout {
            var trebleMax = NotationMapper.TREBLE_TOP_LINE
            var trebleMin = NotationMapper.TREBLE_BOTTOM_LINE
            var bassMax = NotationMapper.BASS_TOP_LINE
            var bassMin = NotationMapper.BASS_BOTTOM_LINE

            for (step in systemSteps) {
                for (note in step.notes) {
                    val shift = octavaByMeasure[step.measureNumber to note.clef] ?: 0
                    val d = note.spelled.diatonicIndex + shift
                    if (note.clef == StaffClef.TREBLE) {
                        if (d > trebleMax) trebleMax = d
                        if (d < trebleMin) trebleMin = d
                    } else {
                        if (d > bassMax) bassMax = d
                        if (d < bassMin) bassMin = d
                    }
                }
            }

            // Extra 3.0 spaces above/below outermost note accommodates ledger lines, stems/beams, 8va/8vb, and fingering.
            val aboveTrebleSp = ((trebleMax - NotationMapper.TREBLE_TOP_LINE).coerceAtLeast(0)) * 0.5f + 3.0f
            val belowTrebleSp = ((NotationMapper.TREBLE_BOTTOM_LINE - trebleMin).coerceAtLeast(0)) * 0.5f
            val aboveBassSp = ((bassMax - NotationMapper.BASS_TOP_LINE).coerceAtLeast(0)) * 0.5f
            val belowBassSp = ((NotationMapper.BASS_BOTTOM_LINE - bassMin).coerceAtLeast(0)) * 0.5f + 3.0f

            return SystemVerticalLayout(
                topHeadroomSp = maxOf(MIN_TOP_SP, aboveTrebleSp),
                interStaffGapSp = maxOf(MIN_MID_SP, belowTrebleSp + aboveBassSp + 3.2f),
                bottomHeadroomSp = maxOf(MIN_BOTTOM_SP, belowBassSp),
            )
        }
    }
}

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
     * Chooses the display clef for a note while preserving its logical hand assignment.
     * Prevents extreme cross-staff passages (e.g. a left-hand part playing E5/G5/B5 or
     * a right-hand part playing low bass notes) from piling ledger lines through the other staff.
     */
    fun chooseClef(pitch: Int, hand: HandAssignment): StaffClef = when (hand) {
        HandAssignment.LEFT -> if (pitch >= 67) StaffClef.TREBLE else StaffClef.BASS   // G4+ crosses to treble
        HandAssignment.RIGHT -> if (pitch <= 53) StaffClef.BASS else StaffClef.TREBLE  // F3- crosses to bass
        HandAssignment.BOTH, HandAssignment.MUTE -> if (pitch < 60) StaffClef.BASS else StaffClef.TREBLE
    }

    /**
     * Standard music-engraving second-interval chord displacement:
     * When two simultaneous notes on the same staff are 1 diatonic step apart (e.g. C4 + D4),
     * shifts the displaced notehead horizontally (in notehead-width units: +1f right when stemUp,
     * -1f left when stemDown) so they sit cleanly side-by-side instead of colliding.
     */
    fun computeChordNoteheadOffsets(diatonicIndices: List<Int>, stemUp: Boolean): Map<Int, Float> {
        val unique = diatonicIndices.distinct()
        if (unique.size <= 1) return emptyMap()
        val ordered = if (stemUp) unique.sorted() else unique.sortedDescending()
        val offsets = HashMap<Int, Float>()
        var prevShifted = false
        for (i in 1 until ordered.size) {
            val prev = ordered[i - 1]
            val cur = ordered[i]
            if (kotlin.math.abs(cur - prev) == 1 && !prevShifted) {
                offsets[cur] = if (stemUp) 1f else -1f
                prevShifted = true
            } else {
                prevShifted = false
            }
        }
        return offsets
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

    /**
     * Suggests octave transposition per (measureNumber, clef) in diatonic steps:
     *  - -7 for treble 8va (draw one octave lower when notes sit >= D6 with none below C5)
     *  - +7 for bass 8vb (draw one octave higher when notes sit <= B1 with none above E3)
     *  - 0 otherwise
     */
    fun planOctavaShifts(measureSteps: List<PracticeStep>, measureNumber: Int): Map<Pair<Int, StaffClef>, Int> {
        val result = HashMap<Pair<Int, StaffClef>, Int>()
        val trebleNotes = measureSteps.flatMap { it.notes }.filter { it.clef == StaffClef.TREBLE }
        if (trebleNotes.isNotEmpty()) {
            val maxD = trebleNotes.maxOf { it.spelled.diatonicIndex }
            val minD = trebleNotes.minOf { it.spelled.diatonicIndex }
            if (maxD >= 43 && minD >= 35) { // D6+ and nothing below C5
                result[measureNumber to StaffClef.TREBLE] = -7
            }
        }
        val bassNotes = measureSteps.flatMap { it.notes }.filter { it.clef == StaffClef.BASS }
        if (bassNotes.isNotEmpty()) {
            val minD = bassNotes.minOf { it.spelled.diatonicIndex }
            val maxD = bassNotes.maxOf { it.spelled.diatonicIndex }
            if (minD <= 13 && maxD <= 23) { // B1- and nothing above E3
                result[measureNumber to StaffClef.BASS] = 7
            }
        }
        return result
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

        // Track active accidentals per (clef, diatonicIndex) inside each measure so
        // natural signs (♮) and repeat-accidental suppressions follow real engraving rules.
        var activeMeasureNum = -1
        val measureAccidentals = HashMap<Pair<StaffClef, Int>, Int>()

        val steps = grouped.entries.mapIndexed { index, (tick, notesAtTick) ->
            val keySig = score.keySignatures.lastOrNull { it.tick <= tick } ?: score.initialKeySignature
            val measure = measures.lastOrNull { it.startTick <= tick } ?: measures.first()
            if (measure.number != activeMeasureNum) {
                activeMeasureNum = measure.number
                measureAccidentals.clear()
            }
            val beatLength = tpq.toDouble() * (4.0 / measure.timeSig.denominator.coerceAtLeast(1))
            val beatInMeasure = ((tick - measure.startTick).toDouble() / beatLength) + 1.0

            val staffNotes = notesAtTick
                .sortedBy { it.first.pitch }
                .map { (event, hand) ->
                    val clef = chooseClef(event.pitch, hand)
                    val base = spellPitch(event.pitch, keySig.sharpsFlats)
                    val key = clef to base.diatonicIndex
                    val diatonicLetter = ((base.diatonicIndex % 7) + 7) % 7
                    val expectedAcc = measureAccidentals[key]
                        ?: keySignatureAccidental(diatonicLetter, keySig.sharpsFlats)
                    val showAcc = base.accidental != expectedAcc
                    if (showAcc) {
                        measureAccidentals[key] = base.accidental
                    }
                    StaffNote(
                        event = event,
                        hand = hand,
                        clef = clef,
                        spelled = base.copy(showAccidental = showAcc),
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
        if (score.measureBoundaries.isNotEmpty()) {
            return score.measureBoundaries.map { mb ->
                val ts = timeSigs.lastOrNull { it.tick <= mb.startTick } ?: timeSigs.first()
                MeasureInfo(
                    number = mb.number,
                    startTick = mb.startTick,
                    lengthTicks = mb.lengthTicks.coerceAtLeast(1L),
                    timeSig = ts,
                )
            }
        }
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
