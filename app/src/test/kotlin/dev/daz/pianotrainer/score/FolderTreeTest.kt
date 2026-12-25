package dev.daz.pianotrainer.score

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FolderTreeTest {

    @Test
    fun createsNestedFoldersAndComputesBreadcrumbs() {
        var s = FolderState()
        s = FolderTree.createFolder(s, "classical", "Classical", null)
        s = FolderTree.createFolder(s, "chopin", "Chopin", "classical")
        s = FolderTree.createFolder(s, "nocturnes", "Nocturnes", "chopin")

        val crumbs = FolderTree.breadcrumbs(s, "nocturnes")
        assertEquals(listOf("Classical", "Chopin", "Nocturnes"), crumbs.map { it.name })
    }

    @Test
    fun movesScoresIntoAndOutOfFolders() {
        var s = FolderState()
        s = FolderTree.createFolder(s, "f1", "Studies", null)
        s = FolderTree.createFolder(s, "f2", "Czerny", "f1")

        s = FolderTree.moveScore(s, "scoreA", "f2")
        assertEquals("f2", FolderTree.folderOfScore(s, "scoreA"))

        // Move up one level (out of f2 into f1)
        s = FolderTree.moveScore(s, "scoreA", "f1")
        assertEquals("f1", FolderTree.folderOfScore(s, "scoreA"))

        // Move to Root
        s = FolderTree.moveScore(s, "scoreA", null)
        assertNull(FolderTree.folderOfScore(s, "scoreA"))
    }

    @Test
    fun preventsFolderCycleWhenMovingIntoSelfOrDescendant() {
        var s = FolderState()
        s = FolderTree.createFolder(s, "a", "A", null)
        s = FolderTree.createFolder(s, "b", "B", "a")
        s = FolderTree.createFolder(s, "c", "C", "b")

        // Moving A into A or C must be ignored.
        assertEquals(s, FolderTree.moveFolder(s, "a", "a"))
        assertEquals(s, FolderTree.moveFolder(s, "a", "c"))

        // Flattened picker excluding A hides A, B, and C.
        assertTrue(FolderTree.flattenedTree(s, excludeSubtreeOf = "a").isEmpty())
    }

    @Test
    fun deleteFolderPromotesChildrenToParentWithoutLosingScores() {
        var s = FolderState()
        s = FolderTree.createFolder(s, "rootChild", "Parent", null)
        s = FolderTree.createFolder(s, "mid", "Middle", "rootChild")
        s = FolderTree.createFolder(s, "leaf", "Leaf", "mid")
        s = FolderTree.moveScore(s, "s1", "mid")

        s = FolderTree.deleteFolderPromotingChildren(s, "mid")
        assertEquals(2, s.folders.size)
        assertEquals("rootChild", s.folders.first { it.id == "leaf" }.parentId)
        assertEquals("rootChild", FolderTree.folderOfScore(s, "s1"))
    }
}
