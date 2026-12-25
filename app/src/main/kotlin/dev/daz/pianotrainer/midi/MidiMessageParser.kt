package dev.daz.pianotrainer.midi

/**
 * Pure-Kotlin streaming MIDI 1.0 message parser.
 *
 * Handles:
 * - Multi-message packets (coalesced MIDI messages in a single callback buffer)
 * - Running Status
 * - Note On with velocity 0 normalized to Note Off
 * - Sustain / Control Change messages
 * - System Real-Time bytes (0xF8–0xFF, e.g. Active Sensing 0xFE, Clock 0xF8) filtered cleanly
 * - SysEx framing (0xF0 ... 0xF7) skipped without corrupting running status
 */
class MidiMessageParser {
    private var runningStatus: Int = 0
    private var dataBytes = IntArray(2)
    private var dataIndex = 0
    private var expectedDataBytes = 0
    private var inSysEx = false

    fun reset() {
        runningStatus = 0
        dataIndex = 0
        expectedDataBytes = 0
        inSysEx = false
    }

    fun parse(
        bytes: ByteArray,
        offset: Int = 0,
        count: Int = bytes.size - offset,
        timestampNanos: Long = 0L,
    ): List<MidiEvent> {
        if (count <= 0) return emptyList()
        val end = (offset + count).coerceAtMost(bytes.size)
        val events = ArrayList<MidiEvent>()

        var i = offset.coerceAtLeast(0)
        while (i < end) {
            val b = bytes[i].toInt() and 0xFF
            i++

            // System Real-Time messages (0xF8..0xFF) can appear anywhere and do not affect running status.
            if (b >= 0xF8) {
                continue
            }

            // Inside SysEx, skip everything until End-of-SysEx (0xF7) or another status byte.
            if (inSysEx) {
                if (b == 0xF7) {
                    inSysEx = false
                } else if (b >= 0x80) {
                    // Unterminated SysEx followed by a new status byte.
                    inSysEx = false
                    handleStatusByte(b, events, timestampNanos)
                }
                continue
            }

            if (b >= 0x80) {
                handleStatusByte(b, events, timestampNanos)
                continue
            }

            // Data byte (0x00..0x7F)
            if (expectedDataBytes == 0 || runningStatus == 0) {
                continue
            }

            dataBytes[dataIndex++] = b
            if (dataIndex >= expectedDataBytes) {
                emitChannelMessage(runningStatus, dataBytes, timestampNanos, events)
                dataIndex = 0
                // Keep runningStatus and expectedDataBytes active for channel voice messages.
            }
        }

        return events
    }

    private fun handleStatusByte(
        status: Int,
        events: MutableList<MidiEvent>,
        timestampNanos: Long,
    ) {
        dataIndex = 0
        when {
            status == 0xF0 -> {
                inSysEx = true
                runningStatus = 0
                expectedDataBytes = 0
            }
            status == 0xF7 -> {
                inSysEx = false
            }
            status in 0xF1..0xF6 -> {
                // System Common messages clear running status per MIDI 1.0 spec.
                runningStatus = 0
                expectedDataBytes = 0
            }
            else -> {
                // Channel Voice message (0x80..0xEF)
                runningStatus = status
                expectedDataBytes = channelDataLength(status)
                if (expectedDataBytes == 0) {
                    emitChannelMessage(status, dataBytes, timestampNanos, events)
                }
            }
        }
    }

    private fun emitChannelMessage(
        status: Int,
        data: IntArray,
        timestampNanos: Long,
        events: MutableList<MidiEvent>,
    ) {
        val type = status and 0xF0
        val channel = status and 0x0F
        when (type) {
            0x90 -> {
                val note = data[0]
                val velocity = data[1]
                if (velocity == 0) {
                    events.add(MidiEvent.NoteOff(timestampNanos, channel, note, 0))
                } else {
                    events.add(MidiEvent.NoteOn(timestampNanos, channel, note, velocity))
                }
            }
            0x80 -> {
                events.add(MidiEvent.NoteOff(timestampNanos, channel, data[0], data[1]))
            }
            0xB0 -> {
                events.add(MidiEvent.ControlChange(timestampNanos, channel, data[0], data[1]))
            }
            else -> {
                val len = channelDataLength(status)
                val raw = ByteArray(1 + len)
                raw[0] = status.toByte()
                for (j in 0 until len) {
                    raw[j + 1] = data[j].toByte()
                }
                events.add(MidiEvent.RawMessage(timestampNanos, raw, channel))
            }
        }
    }

    private fun channelDataLength(status: Int): Int = when (status and 0xF0) {
        0xC0, 0xD0 -> 1 // Program Change, Channel Pressure
        0x80, 0x90, 0xA0, 0xB0, 0xE0 -> 2 // Note Off/On, Poly Pressure, CC, Pitch Bend
        else -> 0
    }
}
