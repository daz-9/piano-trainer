package dev.daz.pianotrainer.score

import android.content.Context

data class SavedScorePrefs(
    val trackAssignments: Map<Int, HandAssignment> = emptyMap(),
    val splitPoint: Int = 60,
    val tempoPercent: Int = 100,
)

/**
 * Lightweight per-score preferences backed by SharedPreferences.
 * Preserves track assignments, split point, and tempo % across app restarts and in-place upgrades.
 */
class ScorePrefsRepository(context: Context) {
    private val prefs = context.applicationContext
        .getSharedPreferences("piano_trainer_score_prefs", Context.MODE_PRIVATE)

    fun load(scoreId: String): SavedScorePrefs {
        val rawMap = prefs.getString("tracks:$scoreId", null).orEmpty()
        val assignments = LinkedHashMap<Int, HandAssignment>()
        if (rawMap.isNotBlank()) {
            rawMap.split(';').forEach { entry ->
                val parts = entry.split('=')
                if (parts.size == 2) {
                    val idx = parts[0].toIntOrNull()
                    val hand = runCatching { HandAssignment.valueOf(parts[1]) }.getOrNull()
                    if (idx != null && hand != null) {
                        assignments[idx] = hand
                    }
                }
            }
        }
        val splitPoint = prefs.getInt("split:$scoreId", 60).coerceIn(48, 72)
        val tempoPercent = prefs.getInt("tempo:$scoreId", 100).coerceIn(25, 120)
        return SavedScorePrefs(
            trackAssignments = assignments,
            splitPoint = splitPoint,
            tempoPercent = tempoPercent,
        )
    }

    fun save(scoreId: String, value: SavedScorePrefs) {
        val serialized = value.trackAssignments.entries.joinToString(";") { (k, v) -> "$k=${v.name}" }
        prefs.edit()
            .putString("tracks:$scoreId", serialized)
            .putInt("split:$scoreId", value.splitPoint.coerceIn(48, 72))
            .putInt("tempo:$scoreId", value.tempoPercent.coerceIn(25, 120))
            .apply()
    }

    fun loadSimpleMode(): Boolean = prefs.getBoolean("global:simple_mode", false)

    fun saveSimpleMode(enabled: Boolean) {
        prefs.edit().putBoolean("global:simple_mode", enabled).apply()
    }

    fun loadPianoVoice(): String = prefs.getString("global:piano_voice", "MDA_PIANO") ?: "MDA_PIANO"

    fun savePianoVoice(voiceName: String) {
        prefs.edit().putString("global:piano_voice", voiceName).apply()
    }

    fun loadReverbEnabled(): Boolean = prefs.getBoolean("global:reverb_enabled", true)

    fun saveReverbEnabled(enabled: Boolean) {
        prefs.edit().putBoolean("global:reverb_enabled", enabled).apply()
    }

    fun loadMinHitVelocity(): Int = prefs.getInt("global:min_hit_velocity", 1).coerceIn(1, 64)

    fun saveMinHitVelocity(minVelocity: Int) {
        prefs.edit().putInt("global:min_hit_velocity", minVelocity.coerceIn(1, 64)).apply()
    }

    fun loadDurationTracking(): Boolean = prefs.getBoolean("global:duration_tracking", true)

    fun saveDurationTracking(enabled: Boolean) {
        prefs.edit().putBoolean("global:duration_tracking", enabled).apply()
    }

    fun loadLibrarySort(): String = prefs.getString("global:library_sort", "RECENT") ?: "RECENT"

    fun saveLibrarySort(sortName: String) {
        prefs.edit().putString("global:library_sort", sortName).apply()
    }

    fun loadLastOpenedAt(scoreId: String): Long = prefs.getLong("opened:$scoreId", 0L)

    fun markScoreOpened(scoreId: String, timestampMs: Long = System.currentTimeMillis()) {
        prefs.edit().putLong("opened:$scoreId", timestampMs).apply()
    }

    fun loadThemeMode(): String = prefs.getString("global:theme_mode", "DARK") ?: "DARK"

    fun saveThemeMode(modeName: String) {
        prefs.edit().putString("global:theme_mode", modeName).apply()
    }

    fun loadThemePalette(): String = prefs.getString("global:theme_palette", "SLATE") ?: "SLATE"

    fun saveThemePalette(paletteName: String) {
        prefs.edit().putString("global:theme_palette", paletteName).apply()
    }

    fun loadDarkSheetMusic(): Boolean = prefs.getBoolean("global:dark_sheet_music", false)

    fun saveDarkSheetMusic(enabled: Boolean) {
        prefs.edit().putBoolean("global:dark_sheet_music", enabled).apply()
    }

    fun loadTitleOverride(scoreId: String): String? =
        prefs.getString("title:$scoreId", null)?.trim()?.takeIf { it.isNotEmpty() }

    fun saveTitleOverride(scoreId: String, newTitle: String) {
        val clean = newTitle.trim()
        if (clean.isEmpty()) {
            prefs.edit().remove("title:$scoreId").apply()
        } else {
            prefs.edit().putString("title:$scoreId", clean).apply()
        }
    }

    /**
     * Loads user-edited fingering overrides keyed by "trackIndex:startTick:pitch".
     */
    fun loadFingeringOverrides(scoreId: String): Map<String, Int> {
        val raw = prefs.getString("fingers:$scoreId", null).orEmpty()
        if (raw.isBlank()) return emptyMap()
        val map = LinkedHashMap<String, Int>()
        raw.split(';').forEach { entry ->
            val parts = entry.split('=')
            if (parts.size == 2) {
                val f = parts[1].toIntOrNull()
                if (parts[0].isNotBlank() && f != null && f in 1..5) {
                    map[parts[0]] = f
                }
            }
        }
        return map
    }

    fun saveFingeringOverrides(scoreId: String, overrides: Map<String, Int>) {
        val serialized = overrides.entries
            .filter { it.value in 1..5 }
            .joinToString(";") { (k, v) -> "$k=$v" }
        prefs.edit().putString("fingers:$scoreId", serialized).apply()
    }
}
