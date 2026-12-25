package dev.daz.pianotrainer.midi

import android.content.Context
import android.net.Uri
import dev.daz.pianotrainer.score.MidiFileImporter
import java.io.File

data class StoredRecording(
    val id: String,
    val displayName: String,
    val fileName: String,
    val sizeBytes: Long,
    val lastModifiedMs: Long,
    val durationSec: Int,
    val noteCount: Int,
)

/**
 * Local storage for user MIDI recordings in context.filesDir/recordings/.
 * Unnamed recordings use filesystem-safe ISO 8601 timestamp + score name for chronological sorting.
 */
class MidiRecordingRepository(context: Context) {
    private val appContext = context.applicationContext
    private val recordingsDir = File(appContext.filesDir, "recordings").apply { mkdirs() }

    fun saveRecording(
        recording: FinishedRecording,
        customName: String?,
        scoreTitle: String,
    ): StoredRecording {
        val base = customName?.let { MidiRecorder.sanitizeFileName(it) }
            ?.takeIf { it.isNotBlank() }
            ?: MidiRecorder.defaultRecordingName(scoreTitle)

        var target = File(recordingsDir, "$base.mid")
        var suffix = 2
        while (target.exists()) {
            target = File(recordingsDir, "${base}_$suffix.mid")
            suffix++
        }

        val bytes = MidiRecorder.encodeSmf(recording, trackName = target.nameWithoutExtension)
        target.writeBytes(bytes)
        return StoredRecording(
            id = target.name,
            displayName = target.nameWithoutExtension,
            fileName = target.name,
            sizeBytes = target.length(),
            lastModifiedMs = target.lastModified(),
            durationSec = (recording.durationMs / 1000L).toInt(),
            noteCount = recording.noteCount,
        )
    }

    fun listRecordings(): List<StoredRecording> {
        return recordingsDir.listFiles { f -> f.extension.equals("mid", ignoreCase = true) }
            .orEmpty()
            .sortedByDescending { it.name } // ISO timestamps sort chronologically descending
            .map { file ->
                val meta = runCatching { MidiFileImporter.import(file.readBytes(), fallbackTitle = file.nameWithoutExtension) }.getOrNull()
                StoredRecording(
                    id = file.name,
                    displayName = file.nameWithoutExtension,
                    fileName = file.name,
                    sizeBytes = file.length(),
                    lastModifiedMs = file.lastModified(),
                    durationSec = ((meta?.durationMs ?: 0.0) / 1000.0).toInt(),
                    noteCount = meta?.parts?.sumOf { it.noteCount } ?: 0,
                )
            }
    }

    fun deleteRecording(id: String) {
        File(recordingsDir, id).delete()
    }

    fun loadRecordingBytes(id: String): ByteArray? {
        val file = File(recordingsDir, id)
        return if (file.exists()) file.readBytes() else null
    }

    fun renameRecording(id: String, newRawName: String): Result<StoredRecording> = runCatching {
        val src = File(recordingsDir, id)
        if (!src.exists()) error("Recording not found")
        val clean = MidiRecorder.sanitizeFileName(newRawName).ifBlank { error("Name cannot be empty") }
        var target = File(recordingsDir, "$clean.mid")
        if (target.name == src.name) {
            return@runCatching StoredRecording(
                id = src.name,
                displayName = src.nameWithoutExtension,
                fileName = src.name,
                sizeBytes = src.length(),
                lastModifiedMs = src.lastModified(),
                durationSec = 0,
                noteCount = 0,
            )
        }
        var suffix = 2
        while (target.exists()) {
            target = File(recordingsDir, "${clean}_$suffix.mid")
            suffix++
        }
        if (!src.renameTo(target)) error("Could not rename recording")
        val meta = runCatching { MidiFileImporter.import(target.readBytes(), fallbackTitle = target.nameWithoutExtension) }.getOrNull()
        StoredRecording(
            id = target.name,
            displayName = target.nameWithoutExtension,
            fileName = target.name,
            sizeBytes = target.length(),
            lastModifiedMs = target.lastModified(),
            durationSec = ((meta?.durationMs ?: 0.0) / 1000.0).toInt(),
            noteCount = meta?.parts?.sumOf { it.noteCount } ?: 0,
        )
    }

    fun exportToUri(id: String, destinationUri: Uri): Result<Unit> = runCatching {
        val src = File(recordingsDir, id)
        val out = appContext.contentResolver.openOutputStream(destinationUri)
            ?: error("Could not open export destination")
        out.use { it.write(src.readBytes()) }
    }
}
