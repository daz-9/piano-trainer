package dev.daz.pianotrainer.score

import dev.atsushieno.ktmidi.Midi1CompoundMessage
import dev.atsushieno.ktmidi.Midi1Music
import dev.atsushieno.ktmidi.MidiMetaType
import dev.atsushieno.ktmidi.read
import java.nio.charset.Charset
import kotlin.math.pow

/**
 * Parses Standard MIDI Files (.mid / .midi, SMF Type 0/1/2) via ktmidi into our internal Score model.
 */
object MidiFileImporter {
    private data class OpenNote(
        val pitch: Int,
        val velocity: Int,
        val startTick: Long,
        val channel: Int,
    )

    private data class RawTrackNotes(
        val trackIndex: Int,
        val name: String,
        val channels: Set<Int>,
        val notes: List<TupleNote>,
    )

    private data class TupleNote(
        val pitch: Int,
        val velocity: Int,
        val startTick: Long,
        val durationTicks: Long,
        val channel: Int,
    )

    fun import(
        bytes: ByteArray,
        fallbackTitle: String = "Untitled Score",
    ): Score {
        val music = Midi1Music()
        music.read(bytes.toList())

        val tpq = music.deltaTimeSpec.takeIf { it > 0 } ?: 480
        val rawTempos = mutableListOf<Pair<Long, Int>>()
        val timeSignatures = mutableListOf<TimeSigChange>()
        val keySignatures = mutableListOf<KeySigChange>()
        val pedalMarkings = mutableListOf<PedalMarking>()
        var detectedTitle: String? = null
        val rawTracks = mutableListOf<RawTrackNotes>()
        var maxTick = 0L

        music.tracks.forEachIndexed { trackIndex, track ->
            var absoluteTick = 0L
            var trackName = ""
            val openNotes = HashMap<Int, ArrayDeque<OpenNote>>() // key = (channel shl 8) or pitch
            val finishedNotes = mutableListOf<TupleNote>()
            val seenChannels = LinkedHashSet<Int>()

            for (midiEvent in track.events) {
                absoluteTick += midiEvent.deltaTime.coerceAtLeast(0)
                if (absoluteTick > maxTick) maxTick = absoluteTick

                val msg = midiEvent.message
                val status = msg.statusByte.toInt() and 0xFF
                val type = status and 0xF0
                val channel = status and 0x0F

                when {
                    status == 0xFF && msg is Midi1CompoundMessage -> {
                        val metaType = msg.msb.toInt() and 0xFF
                        val extra = msg.extraData ?: continue
                        val start = msg.extraDataOffset
                        val len = msg.extraDataLength
                        if (start < 0 || len < 0 || start + len > extra.size) continue

                        when (metaType) {
                            MidiMetaType.TRACK_NAME -> {
                                val text = decodeText(extra, start, len).trim()
                                if (text.isNotEmpty()) {
                                    trackName = text
                                    if (trackIndex == 0 && detectedTitle == null) {
                                        detectedTitle = text
                                    }
                                }
                            }
                            MidiMetaType.TEMPO -> {
                                if (len >= 3) {
                                    val usPerQuarter =
                                        ((extra[start].toInt() and 0xFF) shl 16) or
                                            ((extra[start + 1].toInt() and 0xFF) shl 8) or
                                            (extra[start + 2].toInt() and 0xFF)
                                    if (usPerQuarter > 0) {
                                        rawTempos.add(absoluteTick to usPerQuarter)
                                    }
                                }
                            }
                            MidiMetaType.TIME_SIGNATURE -> {
                                if (len >= 2) {
                                    val num = extra[start].toInt() and 0xFF
                                    val denPow = extra[start + 1].toInt() and 0xFF
                                    val den = 2.0.pow(denPow.toDouble()).toInt().coerceAtLeast(1)
                                    timeSignatures.add(TimeSigChange(absoluteTick, num, den))
                                }
                            }
                            MidiMetaType.KEY_SIGNATURE -> {
                                if (len >= 2) {
                                    val sf = extra[start].toInt().coerceIn(-7, 7)
                                    val minor = (extra[start + 1].toInt() and 0xFF) != 0
                                    keySignatures.add(KeySigChange(absoluteTick, sf, minor))
                                }
                            }
                        }
                    }

                    type == 0x90 -> {
                        val pitch = msg.msb.toInt() and 0x7F
                        val velocity = msg.lsb.toInt() and 0x7F
                        val key = (channel shl 8) or pitch
                        seenChannels.add(channel)

                        if (velocity > 0) {
                            openNotes.getOrPut(key) { ArrayDeque() }
                                .addLast(OpenNote(pitch, velocity, absoluteTick, channel))
                        } else {
                            closeNote(openNotes, key, absoluteTick, finishedNotes)
                        }
                    }

                    type == 0x80 -> {
                        val pitch = msg.msb.toInt() and 0x7F
                        val key = (channel shl 8) or pitch
                        seenChannels.add(channel)
                        closeNote(openNotes, key, absoluteTick, finishedNotes)
                    }

                    type == 0xB0 -> {
                        val controller = msg.msb.toInt() and 0x7F
                        val value = msg.lsb.toInt() and 0x7F
                        if (controller == 64) {
                            pedalMarkings.add(PedalMarking(tick = absoluteTick, isDown = value >= 64))
                        }
                    }
                }
            }

            // Close any orphaned Note On events cleanly at the end of the track.
            val endTick = maxOf(absoluteTick, maxTick)
            for (queue in openNotes.values) {
                while (queue.isNotEmpty()) {
                    val open = queue.removeFirst()
                    val dur = (endTick - open.startTick).coerceAtLeast(1L)
                    finishedNotes.add(TupleNote(open.pitch, open.velocity, open.startTick, dur, open.channel))
                }
            }

            if (finishedNotes.isNotEmpty()) {
                val sorted = finishedNotes.sortedWith(compareBy<TupleNote> { it.startTick }.thenBy { it.pitch })
                val label = trackName.ifBlank { "Track ${trackIndex + 1}" }
                rawTracks.add(RawTrackNotes(trackIndex, label, seenChannels, sorted))
            }
        }

        val tempoChanges = TempoMap.build(rawTempos, tpq)
        val parts = rawTracks.map { raw ->
            val isPercussion = raw.channels.isNotEmpty() && raw.channels.all { it == 9 }
            val noteEvents = raw.notes.map { n ->
                val startMs = TempoMap.tickToMs(n.startTick, tempoChanges, tpq)
                val endMs = TempoMap.tickToMs(n.startTick + n.durationTicks, tempoChanges, tpq)
                NoteEvent(
                    pitch = n.pitch,
                    velocity = n.velocity,
                    startTick = n.startTick,
                    durationTicks = n.durationTicks,
                    startMs = startMs,
                    durationMs = (endMs - startMs).coerceAtLeast(1.0),
                    channel = n.channel,
                    trackIndex = raw.trackIndex,
                )
            }
            val avgPitch = noteEvents.sumOf { it.pitch }.toDouble() / noteEvents.size
            val defaultHand = inferDefaultHand(
                name = raw.name,
                isPercussion = isPercussion,
                averagePitch = avgPitch,
                partCount = rawTracks.size,
            )
            ScorePart(
                trackIndex = raw.trackIndex,
                name = raw.name,
                channels = raw.channels,
                isPercussion = isPercussion,
                notes = noteEvents,
                defaultHand = defaultHand,
            )
        }

        val sortedTimeSigs = timeSignatures
            .associateBy { it.tick }
            .values
            .sortedBy { it.tick }
            .ifEmpty { listOf(TimeSigChange(0L, 4, 4)) }
        val sortedKeySigs = keySignatures
            .associateBy { it.tick }
            .values
            .sortedBy { it.tick }
            .ifEmpty { listOf(KeySigChange(0L, 0, false)) }

        // Deduplicate consecutive identical pedal states so repeated CC 64=127 events don't spam "Ped.".
        val cleanPedals = mutableListOf<PedalMarking>()
        for (p in pedalMarkings.sortedBy { it.tick }) {
            val prev = cleanPedals.lastOrNull()
            if (prev != null && prev.isDown == p.isDown) continue
            if (prev != null && prev.tick == p.tick && p.isDown == prev.isDown) continue
            cleanPedals.add(p)
        }

        val inferredHairpins = inferHairpinsFromVelocity(parts)

        return Score(
            title = detectedTitle?.takeIf { it.isNotBlank() } ?: fallbackTitle,
            smfFormat = music.format.toInt(),
            ticksPerQuarter = tpq,
            parts = parts,
            tempoChanges = tempoChanges,
            timeSignatures = sortedTimeSigs,
            keySignatures = sortedKeySigs,
            totalTicks = maxTick,
            durationMs = TempoMap.tickToMs(maxTick, tempoChanges, tpq),
            pedalMarkings = cleanPedals,
            hairpins = inferredHairpins,
        )
    }

    /**
     * Standard MIDI Files have no native hairpin event; notation editors like MuseScore export
     * crescendo/diminuendo wedges as smooth monotonic velocity ramps across consecutive notes.
     * Detects runs of >= 3 consecutive upward or downward velocity steps totaling >= 10 units.
     */
    internal fun inferHairpinsFromVelocity(parts: List<ScorePart>): List<HairpinMarking> {
        val melodyPart = parts.filterNot { it.isPercussion }.maxByOrNull { it.notes.size } ?: return emptyList()
        // Collapse simultaneous chord notes to one (tick, avgVelocity) point.
        val points = melodyPart.notes
            .groupBy { it.startTick }
            .toSortedMap()
            .entries
            .map { (tick, notes) -> tick to (notes.sumOf { it.velocity }.toDouble() / notes.size) }
        if (points.size < 4) return emptyList()

        val result = mutableListOf<HairpinMarking>()
        var i = 0
        while (i < points.size - 1) {
            val diff0 = points[i + 1].second - points[i].second
            val dir = when {
                diff0 > 0.5 -> 1
                diff0 < -0.5 -> -1
                else -> 0
            }
            if (dir == 0) {
                i++
                continue
            }
            var j = i + 1
            while (j < points.size - 1) {
                val d = points[j + 1].second - points[j].second
                if ((dir > 0 && d > 0.5) || (dir < 0 && d < -0.5)) {
                    j++
                } else {
                    break
                }
            }
            val stepCount = j - i
            val totalDelta = kotlin.math.abs(points[j].second - points[i].second)
            if (stepCount >= 3 && totalDelta >= 10.0 && points[j].first > points[i].first) {
                result.add(
                    HairpinMarking(
                        startTick = points[i].first,
                        endTick = points[j].first,
                        isCrescendo = dir > 0,
                    ),
                )
            }
            i = j
        }
        return result
    }

    private fun closeNote(
        openNotes: MutableMap<Int, ArrayDeque<OpenNote>>,
        key: Int,
        endTick: Long,
        out: MutableList<TupleNote>,
    ) {
        val queue = openNotes[key] ?: return
        val open = queue.removeFirstOrNull() ?: return
        val dur = (endTick - open.startTick).coerceAtLeast(1L)
        out.add(TupleNote(open.pitch, open.velocity, open.startTick, dur, open.channel))
    }

    private fun inferDefaultHand(
        name: String,
        isPercussion: Boolean,
        averagePitch: Double,
        partCount: Int,
    ): HandAssignment {
        if (isPercussion) return HandAssignment.MUTE
        if (partCount == 1) return HandAssignment.BOTH
        val lower = name.lowercase()
        return when {
            "left" in lower || "bass" in lower || lower == "lh" -> HandAssignment.LEFT
            "right" in lower || "treble" in lower || lower == "rh" -> HandAssignment.RIGHT
            averagePitch < 60.0 -> HandAssignment.LEFT
            else -> HandAssignment.RIGHT
        }
    }

    private fun decodeText(bytes: ByteArray, offset: Int, length: Int): String {
        val utf8 = String(bytes, offset, length, Charsets.UTF_8)
        return if ('\uFFFD' in utf8) {
            String(bytes, offset, length, Charset.forName("ISO-8859-1"))
        } else {
            utf8
        }
    }
}
