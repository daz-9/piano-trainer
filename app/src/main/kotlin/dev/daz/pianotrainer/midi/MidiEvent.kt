package dev.daz.pianotrainer.midi

/**
 * Transport used to connect a MIDI device.
 */
enum class MidiTransport {
    BLE,
    USB,
    OTHER,
}

/**
 * Lightweight descriptor for a discovered or connected MIDI device.
 */
data class MidiDeviceDescriptor(
    val id: String,
    val name: String,
    val transport: MidiTransport,
    val rssi: Int? = null,
    val isConnected: Boolean = false,
)

/**
 * Unified MIDI events emitted by both BLE-MIDI and USB MIDI transports.
 */
sealed interface MidiEvent {
    val timestampNanos: Long
    val channel: Int

    data class NoteOn(
        override val timestampNanos: Long,
        override val channel: Int,
        val note: Int,
        val velocity: Int,
    ) : MidiEvent

    data class NoteOff(
        override val timestampNanos: Long,
        override val channel: Int,
        val note: Int,
        val velocity: Int,
    ) : MidiEvent

    data class ControlChange(
        override val timestampNanos: Long,
        override val channel: Int,
        val controller: Int,
        val value: Int,
    ) : MidiEvent

    data class RawMessage(
        override val timestampNanos: Long,
        val bytes: ByteArray,
        override val channel: Int = -1,
    ) : MidiEvent {
        fun toHexString(): String = bytes.joinToString(" ") { b ->
            "%02X".format(b.toInt() and 0xFF)
        }

        override fun equals(other: Any?): Boolean {
            if (this === other) return true
            if (other !is RawMessage) return false
            return timestampNanos == other.timestampNanos &&
                channel == other.channel &&
                bytes.contentEquals(other.bytes)
        }

        override fun hashCode(): Int {
            var result = timestampNanos.hashCode()
            result = 31 * result + bytes.contentHashCode()
            result = 31 * result + channel
            return result
        }
    }
}

object MidiConstants {
    const val BLE_MIDI_SERVICE_UUID = "03b80e5a-ede8-4b33-a751-6ce34ec4c700"
    const val BLE_MIDI_CHARACTERISTIC_UUID = "7772e5db-3868-4112-a1a9-f2669d106bf3"

    const val CC_SUSTAIN = 64
    const val CC_SOSTENUTO = 66
    const val CC_SOFT = 67

    const val PIANO_MIN_NOTE = 21 // A0
    const val PIANO_MAX_NOTE = 108 // C8

    private val NOTE_NAMES = arrayOf("C", "C#", "D", "D#", "E", "F", "F#", "G", "G#", "A", "A#", "B")

    fun noteName(midiNote: Int): String {
        if (midiNote !in 0..127) return "?"
        val octave = (midiNote / 12) - 1
        return "${NOTE_NAMES[midiNote % 12]}$octave"
    }

    fun isBlackKey(midiNote: Int): Boolean = when (midiNote % 12) {
        1, 3, 6, 8, 10 -> true
        else -> false
    }
}
