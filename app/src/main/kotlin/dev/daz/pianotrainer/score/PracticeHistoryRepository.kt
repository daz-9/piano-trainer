package dev.daz.pianotrainer.score

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * Persists per-score PracticeInsightsTracker stats in context.filesDir/practice_history.json
 * so trouble spots and Practice Coach diagnoses survive leaving a score and app restarts.
 */
class PracticeHistoryRepository(context: Context) {
    private val historyFile = File(context.applicationContext.filesDir, "practice_history.json")

    fun loadTracker(scoreId: String): PracticeInsightsTracker {
        val tracker = PracticeInsightsTracker()
        if (!historyFile.exists()) return tracker
        runCatching {
            val root = JSONObject(historyFile.readText(Charsets.UTF_8))
            val obj = root.optJSONObject(scoreId) ?: return tracker
            tracker.importState(
                totalSteps = obj.optInt("totalSteps", 0),
                totalMisses = obj.optInt("totalMisses", 0),
                trebleMisses = obj.optInt("trebleMisses", 0),
                bassMisses = obj.optInt("bassMisses", 0),
                substitutions = readSubs(obj.optJSONArray("subs")),
                transitions = readTransitions(obj.optJSONArray("transitions")),
            )
        }
        return tracker
    }

    fun saveTracker(scoreId: String, tracker: PracticeInsightsTracker) {
        val root = runCatching {
            if (historyFile.exists()) JSONObject(historyFile.readText(Charsets.UTF_8)) else JSONObject()
        }.getOrElse { JSONObject() }

        val snap = tracker.exportState()
        val obj = JSONObject()
            .put("totalSteps", snap.totalStepsCompleted)
            .put("totalMisses", snap.totalMisses)
            .put("trebleMisses", snap.trebleMisses)
            .put("bassMisses", snap.bassMisses)
            .put(
                "subs",
                JSONArray().apply {
                    for ((k, v) in snap.substitutions) {
                        put(JSONObject().put("exp", k.first).put("prs", k.second).put("cnt", v))
                    }
                },
            )
            .put(
                "transitions",
                JSONArray().apply {
                    for ((k, v) in snap.transitions) {
                        put(
                            JSONObject()
                                .put("from", k.first)
                                .put("to", k.second)
                                .put("misses", v.misses)
                                .put("totalMs", v.totalMs)
                                .put("samples", v.timedSamples),
                        )
                    }
                },
            )
        root.put(scoreId, obj)

        val tmp = File(historyFile.parentFile, "${historyFile.name}.tmp")
        tmp.writeText(root.toString(), Charsets.UTF_8)
        if (!tmp.renameTo(historyFile)) {
            historyFile.writeText(root.toString(), Charsets.UTF_8)
            tmp.delete()
        }
    }

    private fun readSubs(arr: JSONArray?): Map<Pair<Int, Int>, Int> {
        val out = HashMap<Pair<Int, Int>, Int>()
        if (arr == null) return out
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            out[o.optInt("exp") to o.optInt("prs")] = o.optInt("cnt")
        }
        return out
    }

    private fun readTransitions(arr: JSONArray?): Map<Pair<Int, Int>, PracticeInsightsTracker.PersistedTransition> {
        val out = HashMap<Pair<Int, Int>, PracticeInsightsTracker.PersistedTransition>()
        if (arr == null) return out
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            out[o.optInt("from") to o.optInt("to")] = PracticeInsightsTracker.PersistedTransition(
                misses = o.optInt("misses"),
                totalMs = o.optLong("totalMs"),
                timedSamples = o.optInt("samples"),
            )
        }
        return out
    }
}
