package dev.daz.pianotrainer.score

/**
 * Virtual folder node stored in library_index.json.
 * Actual score files stay flat in filesDir/scores/ so score IDs and saved preferences never break.
 */
data class ScoreFolder(
    val id: String,
    val name: String,
    val parentId: String? = null,
    val createdAtMs: Long = 0L,
)

/**
 * Flattened entry for displaying indented folders inside MoveToFolderDialog.
 */
data class FolderTreeItem(
    val folder: ScoreFolder,
    val depth: Int,
)

/**
 * Snapshot of the virtual folder hierarchy + score-to-folder assignments.
 */
data class FolderState(
    val folders: List<ScoreFolder> = emptyList(),
    val scoreFolderIds: Map<String, String> = emptyMap(),
)

/**
 * Pure-Kotlin operations for nested score folders:
 * create, rename, move (with cycle prevention), non-destructive delete, breadcrumbs, and flattening.
 */
object FolderTree {

    fun createFolder(
        state: FolderState,
        id: String,
        rawName: String,
        parentId: String?,
        createdAtMs: Long = 0L,
    ): FolderState {
        val name = rawName.trim()
        require(name.isNotEmpty()) { "Folder name cannot be empty" }
        val safeParent = parentId?.takeIf { pid -> state.folders.any { it.id == pid } }
        val folder = ScoreFolder(id = id, name = name, parentId = safeParent, createdAtMs = createdAtMs)
        return state.copy(folders = state.folders + folder)
    }

    fun renameFolder(
        state: FolderState,
        folderId: String,
        rawNewName: String,
    ): FolderState {
        val name = rawNewName.trim()
        require(name.isNotEmpty()) { "Folder name cannot be empty" }
        return state.copy(
            folders = state.folders.map { f -> if (f.id == folderId) f.copy(name = name) else f },
        )
    }

    /**
     * Non-destructive delete: promotes any direct subfolders and scores up to the deleted folder's parent.
     */
    fun deleteFolderPromotingChildren(
        state: FolderState,
        folderId: String,
    ): FolderState {
        val target = state.folders.firstOrNull { it.id == folderId } ?: return state
        val promotedParent = target.parentId
        val updatedFolders = state.folders
            .filterNot { it.id == folderId }
            .map { f -> if (f.parentId == folderId) f.copy(parentId = promotedParent) else f }

        val updatedAssignments = LinkedHashMap<String, String>()
        for ((scoreId, assignedFolderId) in state.scoreFolderIds) {
            if (assignedFolderId == folderId) {
                if (promotedParent != null) {
                    updatedAssignments[scoreId] = promotedParent
                }
            } else {
                updatedAssignments[scoreId] = assignedFolderId
            }
        }
        return FolderState(folders = updatedFolders, scoreFolderIds = updatedAssignments)
    }

    fun moveScore(
        state: FolderState,
        scoreId: String,
        targetFolderId: String?,
    ): FolderState {
        val updated = LinkedHashMap(state.scoreFolderIds)
        val validTarget = targetFolderId?.takeIf { tid -> state.folders.any { it.id == tid } }
        if (validTarget == null) {
            updated.remove(scoreId)
        } else {
            updated[scoreId] = validTarget
        }
        return state.copy(scoreFolderIds = updated)
    }

    /**
     * Moves a folder under targetParentId (null = root).
     * Rejects moving a folder into itself or into any of its own descendants.
     */
    fun moveFolder(
        state: FolderState,
        folderId: String,
        targetParentId: String?,
    ): FolderState {
        if (state.folders.none { it.id == folderId }) return state
        val validTarget = targetParentId?.takeIf { tid -> state.folders.any { it.id == tid } }
        if (validTarget == folderId) return state
        if (validTarget != null && isDescendant(state, candidateDescendantId = validTarget, ancestorId = folderId)) {
            return state
        }
        return state.copy(
            folders = state.folders.map { f -> if (f.id == folderId) f.copy(parentId = validTarget) else f },
        )
    }

    fun isDescendant(
        state: FolderState,
        candidateDescendantId: String,
        ancestorId: String,
    ): Boolean {
        val byId = state.folders.associateBy { it.id }
        var cur: String? = candidateDescendantId
        val visited = HashSet<String>()
        while (cur != null && visited.add(cur)) {
            val folder = byId[cur] ?: return false
            if (folder.parentId == ancestorId) return true
            cur = folder.parentId
        }
        return false
    }

    fun childFolders(state: FolderState, parentId: String?): List<ScoreFolder> =
        state.folders
            .filter { it.parentId == parentId }
            .sortedBy { it.name.lowercase() }

    /**
     * Returns ordered path from Root (excluded) to currentFolderId (included).
     */
    fun breadcrumbs(state: FolderState, currentFolderId: String?): List<ScoreFolder> {
        if (currentFolderId == null) return emptyList()
        val byId = state.folders.associateBy { it.id }
        val chain = mutableListOf<ScoreFolder>()
        var cur: String? = currentFolderId
        val visited = HashSet<String>()
        while (cur != null && visited.add(cur)) {
            val folder = byId[cur] ?: break
            chain.add(folder)
            cur = folder.parentId
        }
        return chain.reversed()
    }

    /**
     * Depth-first indented list of folders for picker dialogs.
     */
    fun flattenedTree(
        state: FolderState,
        excludeSubtreeOf: String? = null,
    ): List<FolderTreeItem> {
        val result = mutableListOf<FolderTreeItem>()
        fun walk(parentId: String?, depth: Int) {
            for (folder in childFolders(state, parentId)) {
                if (folder.id == excludeSubtreeOf) continue
                result.add(FolderTreeItem(folder = folder, depth = depth))
                walk(folder.id, depth + 1)
            }
        }
        walk(null, 0)
        return result
    }

    fun folderOfScore(state: FolderState, scoreId: String): String? {
        val fid = state.scoreFolderIds[scoreId] ?: return null
        return fid.takeIf { id -> state.folders.any { it.id == id } }
    }

    fun directScoreCount(
        state: FolderState,
        folderId: String,
        existingScoreIds: Set<String>,
    ): Int = state.scoreFolderIds.count { (sid, fid) -> fid == folderId && sid in existingScoreIds }

    fun directSubfolderCount(state: FolderState, folderId: String): Int =
        state.folders.count { it.parentId == folderId }

    fun pruneMissingScores(state: FolderState, existingScoreIds: Set<String>): FolderState {
        val cleaned = state.scoreFolderIds.filterKeys { it in existingScoreIds }
        return if (cleaned.size == state.scoreFolderIds.size) state else state.copy(scoreFolderIds = cleaned)
    }
}
