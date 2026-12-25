package dev.daz.pianotrainer.score

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID

/**
 * Persists the virtual folder hierarchy in context.filesDir/library_index.json
 * using atomic temp-file writes and Android's built-in org.json.
 */
class FolderRepository(context: Context) {
    private val indexFile = File(context.applicationContext.filesDir, "library_index.json")

    fun load(): FolderState {
        if (!indexFile.exists()) return FolderState()
        return runCatching {
            val root = JSONObject(indexFile.readText(Charsets.UTF_8))
            val foldersArr = root.optJSONArray("folders") ?: JSONArray()
            val folders = ArrayList<ScoreFolder>(foldersArr.length())
            for (i in 0 until foldersArr.length()) {
                val obj = foldersArr.optJSONObject(i) ?: continue
                val id = obj.optString("id").takeIf { it.isNotBlank() } ?: continue
                val name = obj.optString("name").takeIf { it.isNotBlank() } ?: continue
                val parentId = if (obj.isNull("parentId")) null else obj.optString("parentId").takeIf { it.isNotBlank() }
                folders.add(
                    ScoreFolder(
                        id = id,
                        name = name,
                        parentId = parentId,
                        createdAtMs = obj.optLong("createdAtMs", 0L),
                    ),
                )
            }

            val scoresObj = root.optJSONObject("scoreFolders") ?: JSONObject()
            val scoreFolders = LinkedHashMap<String, String>()
            val keys = scoresObj.keys()
            while (keys.hasNext()) {
                val scoreId = keys.next()
                val folderId = scoresObj.optString(scoreId).takeIf { it.isNotBlank() }
                if (folderId != null) {
                    scoreFolders[scoreId] = folderId
                }
            }
            FolderState(folders = folders, scoreFolderIds = scoreFolders)
        }.getOrElse { FolderState() }
    }

    fun save(state: FolderState) {
        val root = JSONObject()
        val foldersArr = JSONArray()
        for (f in state.folders) {
            val obj = JSONObject()
                .put("id", f.id)
                .put("name", f.name)
                .put("parentId", f.parentId ?: JSONObject.NULL)
                .put("createdAtMs", f.createdAtMs)
            foldersArr.put(obj)
        }
        root.put("folders", foldersArr)

        val scoresObj = JSONObject()
        for ((scoreId, folderId) in state.scoreFolderIds) {
            scoresObj.put(scoreId, folderId)
        }
        root.put("scoreFolders", scoresObj)

        val tmp = File(indexFile.parentFile, "${indexFile.name}.tmp")
        tmp.writeText(root.toString(), Charsets.UTF_8)
        if (!tmp.renameTo(indexFile)) {
            indexFile.writeText(root.toString(), Charsets.UTF_8)
            tmp.delete()
        }
    }

    fun newFolderId(): String = UUID.randomUUID().toString()
}
