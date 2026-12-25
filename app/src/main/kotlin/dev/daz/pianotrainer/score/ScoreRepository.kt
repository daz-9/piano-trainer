package dev.daz.pianotrainer.score

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import java.io.File
import java.util.UUID

data class StoredScoreEntry(
    val id: String,
    val title: String,
    val fileName: String,
    val bpm: Int,
    val timeSig: String,
    val keySig: String,
    val partCount: Int,
    val noteCount: Int,
    val durationSec: Int,
    val isSample: Boolean = false,
)

/**
 * Simple local file repository storing imported .mid files in context.filesDir/scores/.
 */
class ScoreRepository(context: Context) {
    private val appContext = context.applicationContext
    private val scoresDir = File(appContext.filesDir, "scores").apply { mkdirs() }
    private val prefs = ScorePrefsRepository(appContext)

    fun listScores(): List<StoredScoreEntry> {
        val sampleBase = SampleScoreFactory.buildOdeToJoy()
        val sample = sampleBase.copy(title = prefs.loadTitleOverride(SAMPLE_ID) ?: sampleBase.title).toEntry(
            id = SAMPLE_ID,
            fileName = "built-in",
            isSample = true,
        )
        val supportedExts = setOf("mid", "midi", "musicxml", "xml", "mxl")
        val imported = scoresDir.listFiles { f -> f.extension.lowercase() in supportedExts }
            .orEmpty()
            .sortedByDescending { it.lastModified() }
            .mapNotNull { file ->
                runCatching {
                    val fallback = file.nameWithoutExtension.substringAfter('_', file.nameWithoutExtension)
                    val score = parseFile(file, fallback)
                    val displayTitle = prefs.loadTitleOverride(file.name) ?: score.title
                    score.copy(title = displayTitle).toEntry(
                        id = file.name,
                        fileName = file.name,
                        isSample = false,
                    )
                }.getOrNull()
            }
        return listOf(sample) + imported
    }

    fun importFromUri(uri: Uri): Result<StoredScoreEntry> = runCatching {
        val displayName = resolveDisplayName(uri) ?: "imported.mid"
        val ext = displayName.substringAfterLast('.', "mid").lowercase().let {
            if (it in setOf("mid", "midi", "musicxml", "xml", "mxl")) it else "mid"
        }
        val cleanBase = displayName
            .substringBeforeLast('.')
            .replace(Regex("[^A-Za-z0-9._ -]"), "_")
            .take(48)
            .ifBlank { "score" }

        val bytes = appContext.contentResolver.openInputStream(uri)?.use { it.readBytes() }
            ?: error("Could not read selected file")
        val score = parseBytes(bytes, ext, cleanBase)

        val uniqueFile = File(scoresDir, "${UUID.randomUUID().toString().take(8)}_$cleanBase.$ext")
        uniqueFile.writeBytes(bytes)
        score.toEntry(id = uniqueFile.name, fileName = uniqueFile.name, isSample = false)
    }

    fun loadScore(id: String): Score {
        val base = if (id == SAMPLE_ID) {
            SampleScoreFactory.buildOdeToJoy()
        } else {
            val file = File(scoresDir, id)
            val fallback = file.nameWithoutExtension.substringAfter('_', file.nameWithoutExtension)
            parseFile(file, fallback)
        }
        val override = prefs.loadTitleOverride(id)
        return if (override != null) base.copy(title = override) else base
    }

    fun renameScore(id: String, newTitle: String) {
        prefs.saveTitleOverride(id, newTitle)
    }

    private fun parseFile(file: File, fallbackTitle: String): Score =
        parseBytes(file.readBytes(), file.extension.lowercase(), fallbackTitle)

    private fun parseBytes(bytes: ByteArray, ext: String, fallbackTitle: String): Score = when (ext) {
        "mxl" -> MusicXmlImporter.import(bytes, isCompressedMxl = true, fallbackTitle = fallbackTitle)
        "musicxml", "xml" -> MusicXmlImporter.import(bytes, isCompressedMxl = false, fallbackTitle = fallbackTitle)
        else -> MidiFileImporter.import(bytes, fallbackTitle = fallbackTitle)
    }

    fun deleteScore(id: String) {
        if (id == SAMPLE_ID) return
        File(scoresDir, id).delete()
    }

    private fun resolveDisplayName(uri: Uri): String? {
        return appContext.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
            ?.use { cursor ->
                if (cursor.moveToFirst()) cursor.getString(0) else null
            }
    }

    private fun Score.toEntry(id: String, fileName: String, isSample: Boolean): StoredScoreEntry {
        val key = initialKeySignature
        val keyLabel = formatKeySignature(key.sharpsFlats, key.isMinor)
        return StoredScoreEntry(
            id = id,
            title = title,
            fileName = fileName,
            bpm = initialBpm.toInt(),
            timeSig = "${initialTimeSignature.numerator}/${initialTimeSignature.denominator}",
            keySig = keyLabel,
            partCount = parts.size,
            noteCount = parts.sumOf { it.noteCount },
            durationSec = (durationMs / 1000.0).toInt(),
            isSample = isSample,
        )
    }

    companion object {
        const val SAMPLE_ID = "__sample_ode_to_joy__"

        private val MAJOR_KEYS = arrayOf(
            "Cb", "Gb", "Db", "Ab", "Eb", "Bb", "F",
            "C",
            "G", "D", "A", "E", "B", "F#", "C#",
        )
        private val MINOR_KEYS = arrayOf(
            "Abm", "Ebm", "Bbm", "Fm", "Cm", "Gm", "Dm",
            "Am",
            "Em", "Bm", "F#m", "C#m", "G#m", "D#m", "A#m",
        )

        fun formatKeySignature(sharpsFlats: Int, isMinor: Boolean): String {
            val idx = (sharpsFlats + 7).coerceIn(0, 14)
            return if (isMinor) MINOR_KEYS[idx] else MAJOR_KEYS[idx]
        }
    }
}
