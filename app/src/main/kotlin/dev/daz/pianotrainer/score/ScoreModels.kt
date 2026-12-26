package dev.daz.pianotrainer.score

/**
 * Hand assignment for a track or split-hand part during practice.
 */
enum class HandAssignment {
    RIGHT,
    LEFT,
    BOTH,
    MUTE,
}

/**
 * Format-agnostic note event used by the sheet-music renderer and practice verifier.
 * Decoupled from ktmidi so MusicXML (.musicxml / .mxl) can populate the same model later.
 */
data class NoteEvent(
    val pitch: Int,
    val velocity: Int,
    val startTick: Long,
    val durationTicks: Long,
    val startMs: Double,
    val durationMs: Double,
    val channel: Int,
    val trackIndex: Int,
    val fingering: Int? = null,
    val tieStart: Boolean = false,
    val slurStart: Boolean = false,
    val slurEnd: Boolean = false,
    val staccato: Boolean = false,
    val accent: Boolean = false,
    val fermata: Boolean = false,
    val voice: Int = 1,
    val isGrace: Boolean = false,
    val trill: Boolean = false,
    val mordent: Boolean = false,
) {
    val endTick: Long get() = startTick + durationTicks
    val endMs: Double get() = startMs + durationMs
}

data class TempoChange(
    val tick: Long,
    val microsecondsPerQuarter: Int,
    val startMs: Double,
) {
    val bpm: Double get() = 60_000_000.0 / microsecondsPerQuarter.coerceAtLeast(1)
}

data class TimeSigChange(
    val tick: Long,
    val numerator: Int,
    val denominator: Int,
)

/**
 * @param sharpsFlats -7 (Cb/Abm) .. 0 (C/Am) .. +7 (C#/A#m)
 */
data class KeySigChange(
    val tick: Long,
    val sharpsFlats: Int,
    val isMinor: Boolean,
)

/**
 * Dynamic marking (e.g. "pp", "p", "mp", "mf", "f", "ff") anchored at a MIDI tick.
 */
data class DynamicMarking(
    val tick: Long,
    val label: String,
)

/**
 * Sustain/damper pedal marking (CC 64 / MusicXML <pedal>):
 * [isDown] = true draws "Ped.", false draws the release asterisk "*".
 */
data class PedalMarking(
    val tick: Long,
    val isDown: Boolean,
)

/**
 * Dynamic hairpin wedge (crescendo "<" or decrescendo ">") spanning [startTick]..[endTick].
 */
data class HairpinMarking(
    val startTick: Long,
    val endTick: Long,
    val isCrescendo: Boolean,
)

data class ScorePart(
    val trackIndex: Int,
    val name: String,
    val channels: Set<Int>,
    val isPercussion: Boolean,
    val notes: List<NoteEvent>,
    val defaultHand: HandAssignment,
) {
    val noteCount: Int get() = notes.size
    val minPitch: Int? get() = notes.minOfOrNull { it.pitch }
    val maxPitch: Int? get() = notes.maxOfOrNull { it.pitch }
    val averagePitch: Double
        get() = if (notes.isEmpty()) 60.0 else notes.sumOf { it.pitch }.toDouble() / notes.size
}

/**
 * Explicit measure boundary from MusicXML (preserves pickup / anacrusis measures and partial bars).
 */
data class MeasureBoundary(
    val number: Int,
    val startTick: Long,
    val lengthTicks: Long,
)

/**
 * Repeat barline and volta (1st/2nd ending) markings attached to a measure number.
 */
data class MeasureRepeatInfo(
    val measureNumber: Int,
    val repeatStart: Boolean = false,
    val repeatEnd: Boolean = false,
    val voltaLabel: String? = null,
    val voltaStart: Boolean = false,
    val voltaEnd: Boolean = false,
)

data class Score(
    val title: String,
    val smfFormat: Int,
    val ticksPerQuarter: Int,
    val parts: List<ScorePart>,
    val tempoChanges: List<TempoChange>,
    val timeSignatures: List<TimeSigChange>,
    val keySignatures: List<KeySigChange>,
    val totalTicks: Long,
    val durationMs: Double,
    val dynamics: List<DynamicMarking> = emptyList(),
    val pedalMarkings: List<PedalMarking> = emptyList(),
    val hairpins: List<HairpinMarking> = emptyList(),
    val measureBoundaries: List<MeasureBoundary> = emptyList(),
    val repeatInfos: List<MeasureRepeatInfo> = emptyList(),
) {
    val initialBpm: Double
        get() = tempoChanges.firstOrNull()?.bpm ?: 120.0

    val initialTimeSignature: TimeSigChange
        get() = timeSignatures.firstOrNull() ?: TimeSigChange(0L, 4, 4)

    val initialKeySignature: KeySigChange
        get() = keySignatures.firstOrNull() ?: KeySigChange(0L, 0, false)
}

/**
 * Converts absolute MIDI ticks to milliseconds using a sorted list of tempo changes.
 */
object TempoMap {
    const val DEFAULT_US_PER_QUARTER = 500_000 // 120 BPM

    fun build(
        rawChanges: List<Pair<Long, Int>>,
        ticksPerQuarter: Int,
    ): List<TempoChange> {
        val tpq = ticksPerQuarter.coerceAtLeast(1)
        val sorted = rawChanges
            .filter { it.first >= 0L && it.second > 0 }
            .sortedBy { it.first }
            .fold(mutableListOf<Pair<Long, Int>>()) { acc, pair ->
                if (acc.isNotEmpty() && acc.last().first == pair.first) {
                    acc[acc.lastIndex] = pair // Latest tempo event at the same tick wins.
                } else {
                    acc.add(pair)
                }
                acc
            }

        val effective = if (sorted.isEmpty() || sorted.first().first > 0L) {
            listOf(0L to DEFAULT_US_PER_QUARTER) + sorted
        } else {
            sorted
        }

        val result = ArrayList<TempoChange>(effective.size)
        var currentMs = 0.0
        for (i in effective.indices) {
            val (tick, usPerQuarter) = effective[i]
            if (i > 0) {
                val (prevTick, prevUsPerQuarter) = effective[i - 1]
                val deltaTicks = tick - prevTick
                currentMs += ticksToMsDelta(deltaTicks, prevUsPerQuarter, tpq)
            }
            result.add(TempoChange(tick = tick, microsecondsPerQuarter = usPerQuarter, startMs = currentMs))
        }
        return result
    }

    fun tickToMs(
        tick: Long,
        tempoChanges: List<TempoChange>,
        ticksPerQuarter: Int,
    ): Double {
        if (tick <= 0L) return 0.0
        val tpq = ticksPerQuarter.coerceAtLeast(1)
        if (tempoChanges.isEmpty()) {
            return ticksToMsDelta(tick, DEFAULT_US_PER_QUARTER, tpq)
        }
        val active = tempoChanges.lastOrNull { it.tick <= tick } ?: tempoChanges.first()
        val deltaTicks = tick - active.tick
        return active.startMs + ticksToMsDelta(deltaTicks, active.microsecondsPerQuarter, tpq)
    }

    private fun ticksToMsDelta(deltaTicks: Long, usPerQuarter: Int, tpq: Int): Double =
        (deltaTicks.toDouble() * usPerQuarter.toDouble()) / (tpq.toDouble() * 1000.0)
}
