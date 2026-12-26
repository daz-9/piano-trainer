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
    fun generatesTwoOctaveScalesAcrossModes() {
        val naturalMinor = DrillGenerator.build(
            DrillConfig(rootPitchClass = 9, mode = DrillMode.NATURAL_MINOR, pattern = DrillPattern.SCALE, octaves = 2, hands = DrillHands.LEFT),
        )
        assertEquals(1, naturalMinor.parts.size)
        assertEquals(HandAssignment.LEFT, naturalMinor.parts[0].defaultHand)
        // 2 octaves up (15) + down (14) = 29 notes
        assertEquals(29, naturalMinor.parts[0].noteCount)
        assertEquals(57, naturalMinor.parts[0].notes.first().pitch) // A3

        val harmonicMinor = DrillGenerator.build(
            DrillConfig(rootPitchClass = 9, mode = DrillMode.HARMONIC_MINOR, pattern = DrillPattern.SCALE, octaves = 1, hands = DrillHands.RIGHT),
        )
        // Raised 7th in A harmonic minor (A4=69) is G#5 (80)
        assertTrue(harmonicMinor.parts[0].notes.any { it.pitch == 80 })

        val dorian = DrillGenerator.build(
            DrillConfig(rootPitchClass = 2, mode = DrillMode.DORIAN, pattern = DrillPattern.SCALE, octaves = 1, hands = DrillHands.RIGHT),
        )
        assertEquals(15, dorian.parts[0].noteCount)
        assertEquals(62, dorian.parts[0].notes.first().pitch) // D4
    }

    @Test
    fun generatesArpeggiosAndDiatonicTriads() {
        val arp = DrillGenerator.build(
            DrillConfig(rootPitchClass = 7, mode = DrillMode.MAJOR, pattern = DrillPattern.ARPEGGIO, octaves = 2, hands = DrillHands.RIGHT),
        )
        assertEquals(1, arp.parts.size)
        assertEquals(13, arp.parts[0].noteCount) // (3*2 + 1) up + 6 down = 13

        val triads = DrillGenerator.build(
            DrillConfig(rootPitchClass = 0, mode = DrillMode.MAJOR, pattern = DrillPattern.TRIADS, hands = DrillHands.BOTH),
        )
        assertEquals(2, triads.parts.size)
        assertEquals(24, triads.parts[0].noteCount) // 8 diatonic triads * 3 notes
        assertEquals(24, triads.parts[1].noteCount)
    }
}
