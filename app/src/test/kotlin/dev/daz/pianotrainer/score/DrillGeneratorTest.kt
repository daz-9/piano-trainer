package dev.daz.pianotrainer.score

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DrillGeneratorTest {

    @Test
    fun generatesOneOctaveMajorScaleForBothHands() {
        val score = DrillGenerator.build(
            DrillConfig(
                rootPitchClass = 0, // C
                mode = DrillMode.MAJOR,
                pattern = DrillPattern.SCALE,
                octaves = 1,
                hands = DrillHands.BOTH,
            ),
        )
        assertEquals(2, score.parts.size)
        // C major 1 octave up (8) + down (7) = 15 notes per hand
        assertEquals(15, score.parts[0].noteCount)
        assertEquals(15, score.parts[1].noteCount)
        assertEquals(60, score.parts[0].notes.first().pitch)
        assertEquals(48, score.parts[1].notes.first().pitch)
    }

    @Test
    fun generatesArpeggiosAndDiatonicTriads() {
        val arp = DrillGenerator.build(
            DrillConfig(rootPitchClass = 7, mode = DrillMode.MAJOR, pattern = DrillPattern.ARPEGGIO, octaves = 2, hands = DrillHands.RIGHT),
        )
        assertEquals(1, arp.parts.size)
        assertTrue(arp.parts[0].noteCount == 13) // (3*2 + 1) up + 6 down = 13

        val triads = DrillGenerator.build(
            DrillConfig(rootPitchClass = 0, mode = DrillMode.MAJOR, pattern = DrillPattern.TRIADS, hands = DrillHands.RIGHT),
        )
        assertEquals(24, triads.parts[0].noteCount) // 8 diatonic triads * 3 notes
    }
}
