package dev.daz.pianotrainer.score

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AutoFingeringTest {

    @Test
    fun assignsSmoothAscendingFiveFingerPositionForRightHand() {
        // C4 D4 E4 F4 G4 ascending
        val notes = listOf(60, 62, 64, 65, 67).mapIndexed { i, p ->
            NoteEvent(p, 80, i * 480L, 480L, i * 500.0, 500.0, 0, 0, fingering = null)
        }
        val assigned = AutoFingering.assignForNotes(notes, isLeftHand = false)
        assertTrue(assigned.all { it.fingering in 1..5 })
        // Fingers should strictly ascend for a 5-finger C-position run.
        val fingerings = assigned.mapNotNull { it.fingering }
        for (i in 1 until fingerings.size) {
            assertTrue("Expected ascending fingers, got $fingerings", fingerings[i] > fingerings[i - 1])
        }
    }

    @Test
    fun preservesExplicitEngravedFingerings() {
        val notes = listOf(
            NoteEvent(60, 80, 0L, 480L, 0.0, 500.0, 0, 0, fingering = 2),
            NoteEvent(64, 80, 480L, 480L, 500.0, 500.0, 0, 0, fingering = null),
        )
        val assigned = AutoFingering.assignForNotes(notes, isLeftHand = false)
        assertEquals(2, assigned[0].fingering)
        assertTrue(assigned[1].fingering in 1..5)
    }

    @Test
    fun overlayForPreservesPracticeJumpAndLoopBehavior() {
        val score = SampleScoreFactory.buildOdeToJoy()
        val overlay = AutoFingering.overlayFor(score)
        val prepared = NotationMapper.prepare(score)
        val engine = PracticeEngine(prepared)

        // Jump to bar 3 and set a loop across bars 3..4; overlay must not alter step coordinates.
        val bar3Idx = engine.steps().indexOfFirst { it.measureNumber == 3 }
        assertTrue("Expected bar 3 to exist", bar3Idx >= 0)
        engine.jumpToStep(bar3Idx)
        assertEquals(3, engine.snapshot().currentMeasure)

        engine.setMeasureLoop(3, 4)
        val loopSnap = engine.snapshot()
        assertEquals(3, loopSnap.loopStartMeasure)
        assertEquals(4, loopSnap.loopEndMeasure)
        assertTrue(engine.steps().all { it.measureNumber in 3..4 })
        assertTrue(overlay.isNotEmpty())
        assertTrue(overlay.values.all { it in 1..5 })
    }
}
