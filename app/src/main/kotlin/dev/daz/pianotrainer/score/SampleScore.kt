package dev.daz.pianotrainer.score

/**
 * Generates a small built-in two-hand exercise so the user can test sheet-music rendering
 * and live right/wrong feedback on the Roland FP-10 before importing a .mid file.
 */
object SampleScoreFactory {
    fun buildOdeToJoy(): Score {
        val tpq = 480
        val tempo = TempoMap.build(listOf(0L to 500_000), tpq) // 120 BPM

        // Right hand melody: E E F G | G F E D | C C D E | E D D (in beats)
        val rhPitches = listOf(
            64, 64, 65, 67,
            67, 65, 64, 62,
            60, 60, 62, 64,
            64, 62, 62,
        )
        val rhDurationsBeats = listOf(
            1, 1, 1, 1,
            1, 1, 1, 1,
            1, 1, 1, 1,
            1, 1, 2,
        )
        // Standard beginner C-position right-hand fingerings for Ode to Joy
        val rhFingerings = listOf(
            3, 3, 4, 5,
            5, 4, 3, 2,
            1, 1, 2, 3,
            3, 2, 2,
        )
        var tick = 0L
        val rhNotes = rhPitches.indices.map { i ->
            val durTicks = rhDurationsBeats[i].toLong() * tpq
            val startMs = TempoMap.tickToMs(tick, tempo, tpq)
            val endMs = TempoMap.tickToMs(tick + durTicks, tempo, tpq)
            NoteEvent(
                pitch = rhPitches[i],
                velocity = 84,
                startTick = tick,
                durationTicks = durTicks,
                startMs = startMs,
                durationMs = endMs - startMs,
                channel = 0,
                trackIndex = 0,
                fingering = rhFingerings[i],
            ).also { tick += durTicks }
        }

        // Left hand simple chord/bass accompaniment (measure-by-measure)
        val lhPitches = listOf(48, 55, 48, 55, 48, 55, 48, 55) // C3, G3
        val lhFingerings = listOf(5, 1, 5, 1, 5, 1, 5, 1)
        var lhTick = 0L
        val lhNotes = lhPitches.mapIndexed { idx, pitch ->
            val durTicks = tpq.toLong() * 2L
            val startMs = TempoMap.tickToMs(lhTick, tempo, tpq)
            val endMs = TempoMap.tickToMs(lhTick + durTicks, tempo, tpq)
            NoteEvent(
                pitch = pitch,
                velocity = 70,
                startTick = lhTick,
                durationTicks = durTicks,
                startMs = startMs,
                durationMs = endMs - startMs,
                channel = 1,
                trackIndex = 1,
                fingering = lhFingerings[idx],
            ).also { lhTick += durTicks }
        }

        val totalTicks = maxOf(tick, lhTick)
        return Score(
            title = "Ode to Joy (Built-in Sample)",
            smfFormat = 1,
            ticksPerQuarter = tpq,
            parts = listOf(
                ScorePart(0, "Right Hand", setOf(0), false, rhNotes, HandAssignment.RIGHT),
                ScorePart(1, "Left Hand", setOf(1), false, lhNotes, HandAssignment.LEFT),
            ),
            tempoChanges = tempo,
            timeSignatures = listOf(TimeSigChange(0L, 4, 4)),
            keySignatures = listOf(KeySigChange(0L, 0, false)),
            totalTicks = totalTicks,
            durationMs = TempoMap.tickToMs(totalTicks, tempo, tpq),
        )
    }
}
