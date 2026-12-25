package dev.daz.pianotrainer.midi

import java.io.ByteArrayOutputStream
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

data class RecordedMidiEvent(
    val offsetMs: Long,
    val statusByte: Int,
    val data1: Int,
    val data2: Int,
)

data class FinishedRecording(
    val events: List<RecordedMidiEvent>,
    val durationMs: Long,
    val noteCount: Int,
)

/**
 * Pure-Kotlin live MIDI recorder that encodes NoteOn, NoteOff, and ControlChange (CC64 sustain, etc.)
 * into a standard SMF Type 0 (.mid) file readable by MuseScore, DAWs, and MidiFileImporter.
 */
class MidiRecorder {
    private val events = mutableListOf<RecordedMidiEvent>()
    private var startTimeMs: Long = 0L
    private var isRecording: Boolean = false
    private var noteOnCount: Int = 0

    fun isActive(): Boolean = isRecording

    fun elapsedMs(nowMs: Long = System.currentTimeMillis()): Long =
        if (isRecording) (nowMs - startTimeMs).coerceAtLeast(0L) else 0L

    fun noteCount(): Int = noteOnCount

    fun start(nowMs: Long = System.currentTimeMillis()) {
        events.clear()
        startTimeMs = nowMs
        noteOnCount = 0
        isRecording = true
    }

    fun record(event: MidiEvent, nowMs: Long = System.currentTimeMillis()) {
        if (!isRecording) return
        val offset = (nowMs - startTimeMs).coerceAtLeast(0L)
        when (event) {
            is MidiEvent.NoteOn -> {
                events.add(RecordedMidiEvent(offset, 0x90 or (event.channel and 0x0F), event.note and 0x7F, event.velocity and 0x7F))
                noteOnCount++
            }
            is MidiEvent.NoteOff -> {
                events.add(RecordedMidiEvent(offset, 0x80 or (event.channel and 0x0F), event.note and 0x7F, event.velocity and 0x7F))
            }
            is MidiEvent.ControlChange -> {
                events.add(RecordedMidiEvent(offset, 0xB0 or (event.channel and 0x0F), event.controller and 0x7F, event.value and 0x7F))
            }
            is MidiEvent.RawMessage -> Unit
        }
    }

    fun stop(nowMs: Long = System.currentTimeMillis()): FinishedRecording {
        val duration = elapsedMs(nowMs)
        isRecording = false
        val snapshot = events.toList()
        val notes = noteOnCount
        events.clear()
        noteOnCount = 0
        return FinishedRecording(events = snapshot, durationMs = duration, noteCount = notes)
    }

    companion object {
        const val TPQN = 480
        private const val US_PER_QUARTER = 500_000 // 120 BPM
        private val ISO_FILENAME_FORMAT: DateTimeFormatter =
            DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH-mm-ss'Z'").withZone(ZoneOffset.UTC)

        /**
         * Generates a filesystem-safe ISO 8601 UTC timestamp + score name, e.g.
         * "2026-12-25T16-43-12Z_Ode_to_Joy".
         */
        fun defaultRecordingName(
            scoreTitle: String,
            instant: Instant = Instant.now(),
        ): String {
            val timestamp = ISO_FILENAME_FORMAT.format(instant)
            val safeScore = sanitizeFileName(scoreTitle).ifBlank { "Score" }
            return "${timestamp}_${safeScore}"
        }

        fun sanitizeFileName(raw: String): String = raw
            .trim()
            .replace(Regex("[/\\\\:*?\"<>|]"), "_")
            .replace(Regex("\\s+"), "_")
            .trim('_')
            .take(64)

        /**
         * Encodes recorded events into a standard SMF Type 0 (.mid) ByteArray.
         */
        fun encodeSmf(
            recording: FinishedRecording,
            trackName: String,
        ): ByteArray {
            val track = ByteArrayOutputStream()

            // Track Name meta event (0xFF 0x03)
            val nameBytes = trackName.toByteArray(Charsets.UTF_8)
            writeVlq(track, 0)
            track.write(0xFF)
            track.write(0x03)
            writeVlq(track, nameBytes.size)
            track.write(nameBytes)

            // Set Tempo meta event: 120 BPM = 500,000 us/quarter
            writeVlq(track, 0)
            track.write(0xFF)
            track.write(0x51)
            track.write(0x03)
            track.write((US_PER_QUARTER shr 16) and 0xFF)
            track.write((US_PER_QUARTER shr 8) and 0xFF)
            track.write(US_PER_QUARTER and 0xFF)

            // Convert elapsed milliseconds -> ticks at 480 TPQN / 120 BPM (0.96 ticks per ms)
            val ticksPerMs = (TPQN.toDouble() * 1000.0) / US_PER_QUARTER.toDouble()
            var lastTick = 0L
            for (ev in recording.events.sortedBy { it.offsetMs }) {
                val absTick = (ev.offsetMs * ticksPerMs).toLong().coerceAtLeast(lastTick)
                val delta = (absTick - lastTick).toInt()
                lastTick = absTick
                writeVlq(track, delta)
                track.write(ev.statusByte and 0xFF)
                track.write(ev.data1 and 0x7F)
                track.write(ev.data2 and 0x7F)
            }

            // End of Track meta event (0xFF 0x2F 0x00)
            writeVlq(track, 0)
            track.write(0xFF)
            track.write(0x2F)
            track.write(0x00)

            val trackBytes = track.toByteArray()
            val out = ByteArrayOutputStream()
            // MThd header: format 0, 1 track, 480 TPQN
            out.write("MThd".toByteArray(Charsets.US_ASCII))
            writeInt32(out, 6)
            writeInt16(out, 0)
            writeInt16(out, 1)
            writeInt16(out, TPQN)

            // MTrk chunk
            out.write("MTrk".toByteArray(Charsets.US_ASCII))
            writeInt32(out, trackBytes.size)
            out.write(trackBytes)
            return out.toByteArray()
        }

        private fun writeVlq(out: ByteArrayOutputStream, value: Int) {
            var v = value.coerceAtLeast(0)
            val buffer = IntArray(5)
            var count = 0
            buffer[count++] = v and 0x7F
            v = v ushr 7
            while (v > 0) {
                buffer[count++] = (v and 0x7F) or 0x80
                v = v ushr 7
            }
            for (i in count - 1 downTo 0) {
                out.write(buffer[i])
            }
        }

        private fun writeInt32(out: ByteArrayOutputStream, v: Int) {
            out.write((v shr 24) and 0xFF)
            out.write((v shr 16) and 0xFF)
            out.write((v shr 8) and 0xFF)
            out.write(v and 0xFF)
        }

        private fun writeInt16(out: ByteArrayOutputStream, v: Int) {
            out.write((v shr 8) and 0xFF)
            out.write(v and 0xFF)
        }
    }
}
