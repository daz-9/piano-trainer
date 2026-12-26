package dev.daz.pianotrainer.score

enum class DrillMode(val label: String, val intervals: IntArray, val sharpsFlats: Int, val isMinor: Boolean) {
    MAJOR("Major", intArrayOf(0, 2, 4, 5, 7, 9, 11), 0, false),
    NATURAL_MINOR("Natural Minor", intArrayOf(0, 2, 3, 5, 7, 8, 10), 0, true),
    HARMONIC_MINOR("Harmonic Minor", intArrayOf(0, 2, 3, 5, 7, 8, 11), 0, true),
    DORIAN("Dorian", intArrayOf(0, 2, 3, 5, 7, 9, 10), 0, true),
    MIXOLYDIAN("Mixolydian", intArrayOf(0, 2, 4, 5, 7, 9, 10), 0, false),
    PENTATONIC("Pentatonic", intArrayOf(0, 2, 4, 7, 9), 0, false),
    BLUES("Blues", intArrayOf(0, 3, 5, 6, 7, 10), 0, true),
}

enum class DrillPattern(val label: String) {
    SCALE("Scale"),
    ARPEGGIO("Arpeggio"),
    TRIADS("Chord Triads"),
}

enum class DrillHands(val label: String) {
    BOTH("Both Hands"),
    RIGHT("Right Only"),
    LEFT("Left Only"),
}

data class DrillConfig(
    val rootPitchClass: Int = 0, // 0 = C .. 11 = B
    val mode: DrillMode = DrillMode.MAJOR,
    val pattern: DrillPattern = DrillPattern.SCALE,
    val octaves: Int = 1,
    val hands: DrillHands = DrillHands.BOTH,
    val bpm: Int = 88,
) {
    val rootName: String get() = DrillGenerator.ROOT_NAMES[rootPitchClass.coerceIn(0, 11)]
}

/**
 * Pure-Kotlin generator for scales, arpeggios, and diatonic triad drills.
 * Outputs a normal [Score] so it reuses PracticeScreen, SheetMusicView, and SimplePianoSynth directly.
 */
object DrillGenerator {
    val ROOT_NAMES = arrayOf("C", "Db", "D", "Eb", "E", "F", "F#", "G", "Ab", "A", "Bb", "B")
    private val MAJOR_KEY_SF = intArrayOf(0, -5, 2, -3, 4, -1, 6, 1, -4, 3, -2, 5)
    private const val TPQ = 480

    fun build(config: DrillConfig): Score {
        val rootPc = config.rootPitchClass.coerceIn(0, 11)
        val octaves = config.octaves.coerceIn(1, 2)
        val rhRoot = 60 + rootPc // C4..B4
        val lhRoot = 48 + rootPc // C3..B3

        val usPerQuarter = (60_000_000.0 / config.bpm.coerceIn(40, 180)).toInt()
        val tempoChanges = TempoMap.build(listOf(0L to usPerQuarter), TPQ)

        val steps = when (config.pattern) {
            DrillPattern.SCALE -> buildScaleSteps(config.mode.intervals, octaves)
            DrillPattern.ARPEGGIO -> buildArpeggioSteps(config.mode.intervals, octaves)
            DrillPattern.TRIADS -> buildTriadSteps(config.mode.intervals)
        }

        val stepDurTicks = when (config.pattern) {
            DrillPattern.TRIADS -> TPQ.toLong() * 2L
            DrillPattern.ARPEGGIO -> TPQ.toLong()
            DrillPattern.SCALE -> TPQ.toLong() / 2L
        }

        val parts = mutableListOf<ScorePart>()
        if (config.hands == DrillHands.BOTH || config.hands == DrillHands.RIGHT) {
            parts.add(
                buildPart(
                    trackIndex = 0,
                    name = "Right Hand",
                    hand = HandAssignment.RIGHT,
                    basePitch = rhRoot,
                    steps = steps,
                    stepDurTicks = stepDurTicks,
                    tempoChanges = tempoChanges,
                ),
            )
        }
        if (config.hands == DrillHands.BOTH || config.hands == DrillHands.LEFT) {
            parts.add(
                buildPart(
                    trackIndex = if (config.hands == DrillHands.BOTH) 1 else 0,
                    name = "Left Hand",
                    hand = HandAssignment.LEFT,
                    basePitch = lhRoot,
                    steps = steps,
                    stepDurTicks = stepDurTicks,
                    tempoChanges = tempoChanges,
                ),
            )
        }

        val totalTicks = steps.size * stepDurTicks
        val keySf = if (config.mode.isMinor) {
            MAJOR_KEY_SF[(rootPc + 3) % 12]
        } else {
            MAJOR_KEY_SF[rootPc]
        }

        return Score(
            title = "${config.rootName} ${config.mode.label} · ${config.pattern.label}",
            smfFormat = 1,
            ticksPerQuarter = TPQ,
            parts = parts,
            tempoChanges = tempoChanges,
            timeSignatures = listOf(TimeSigChange(0L, 4, 4)),
            keySignatures = listOf(KeySigChange(0L, keySf, config.mode.isMinor)),
            totalTicks = totalTicks,
            durationMs = TempoMap.tickToMs(totalTicks, tempoChanges, TPQ),
        )
    }

    private fun buildScaleSteps(intervals: IntArray, octaves: Int): List<List<Int>> {
        val up = mutableListOf<Int>()
        for (oct in 0 until octaves) {
            for (iv in intervals) {
                up.add(oct * 12 + iv)
            }
        }
        up.add(octaves * 12)
        val down = up.dropLast(1).reversed()
        return (up + down).map { listOf(it) }
    }

    private fun buildArpeggioSteps(intervals: IntArray, octaves: Int): List<List<Int>> {
        val chord = if (intervals.size >= 5) {
            intArrayOf(intervals[0], intervals[2], intervals[4])
        } else {
            intArrayOf(0, 4, 7)
        }
        val up = mutableListOf<Int>()
        for (oct in 0 until octaves) {
            for (iv in chord) {
                up.add(oct * 12 + iv)
            }
        }
        up.add(octaves * 12)
        val down = up.dropLast(1).reversed()
        return (up + down).map { listOf(it) }
    }

    private fun buildTriadSteps(intervals: IntArray): List<List<Int>> {
        val n = intervals.size.coerceAtLeast(3)
        fun degree(i: Int): Int = intervals[i % n] + (i / n) * 12
        val count = if (n >= 7) 8 else n + 1
        return (0 until count).map { d ->
            listOf(degree(d), degree(d + 2), degree(d + 4))
        }
    }

    private fun buildPart(
        trackIndex: Int,
        name: String,
        hand: HandAssignment,
        basePitch: Int,
        steps: List<List<Int>>,
        stepDurTicks: Long,
        tempoChanges: List<TempoChange>,
    ): ScorePart {
        val events = mutableListOf<NoteEvent>()
        var tick = 0L
        for (chord in steps) {
            val startMs = TempoMap.tickToMs(tick, tempoChanges, TPQ)
            val endMs = TempoMap.tickToMs(tick + stepDurTicks, tempoChanges, TPQ)
            for (offset in chord) {
                val pitch = (basePitch + offset).coerceIn(21, 108)
                events.add(
                    NoteEvent(
                        pitch = pitch,
                        velocity = 84,
                        startTick = tick,
                        durationTicks = stepDurTicks,
                        startMs = startMs,
                        durationMs = (endMs - startMs).coerceAtLeast(1.0),
                        channel = trackIndex,
                        trackIndex = trackIndex,
                    ),
                )
            }
            tick += stepDurTicks
        }
        return ScorePart(
            trackIndex = trackIndex,
            name = name,
            channels = setOf(trackIndex),
            isPercussion = false,
            notes = events,
            defaultHand = hand,
        )
    }
}
