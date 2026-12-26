package dev.daz.pianotrainer.score

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ChordDetectorTest {

    @Test
    fun detectsEmptyAndSingleNotesIncludingOctaves() {
        assertNull(ChordDetector.detect(emptyList()))
        assertEquals("C", ChordDetector.detect(listOf(60)))
        assertEquals("F#", ChordDetector.detect(listOf(66)))
        assertEquals("C (Octave)", ChordDetector.detect(listOf(48, 60)))
        assertEquals("G (Octave)", ChordDetector.detect(listOf(43, 55, 67)))
    }

    @Test
    fun detectsIntervalsAndCompoundIntervals() {
        assertEquals("Minor 2nd", ChordDetector.detect(listOf(60, 61)))
        assertEquals("Major 2nd", ChordDetector.detect(listOf(60, 62)))
        assertEquals("Minor 3rd", ChordDetector.detect(listOf(60, 63)))
        assertEquals("Major 3rd", ChordDetector.detect(listOf(60, 64)))
        assertEquals("Perfect 4th", ChordDetector.detect(listOf(60, 65)))
        assertEquals("Tritone", ChordDetector.detect(listOf(60, 66)))
        assertEquals("Perfect 5th", ChordDetector.detect(listOf(60, 67)))
        assertEquals("C (Octave)", ChordDetector.detect(listOf(60, 72)))
        assertEquals("C (Octave)", ChordDetector.detect(listOf(48, 72)))
        assertEquals("Compound Major 3rd", ChordDetector.detect(listOf(48, 64)))
    }

    @Test
    fun detectsTriadsAndSuspendedChords() {
        assertEquals("C", ChordDetector.detect(listOf(60, 64, 67)))
        assertEquals("Cm", ChordDetector.detect(listOf(60, 63, 67)))
        assertEquals("Bdim", ChordDetector.detect(listOf(59, 62, 65)))
        assertEquals("Caug", ChordDetector.detect(listOf(60, 64, 68)))
        assertEquals("Csus2", ChordDetector.detect(listOf(60, 62, 67)))
        assertEquals("Dsus4", ChordDetector.detect(listOf(62, 67, 69)))
    }

    @Test
    fun detectsSeventhsSixthsAndSlashInversions() {
        assertEquals("Cmaj7", ChordDetector.detect(listOf(60, 64, 67, 71)))
        assertEquals("G7", ChordDetector.detect(listOf(55, 59, 62, 65)))
        assertEquals("Am7", ChordDetector.detect(listOf(57, 60, 64, 67)))
        assertEquals("C6", ChordDetector.detect(listOf(60, 64, 67, 69)))
        assertEquals("C/E", ChordDetector.detect(listOf(52, 60, 67)))
        assertEquals("C/G", ChordDetector.detect(listOf(55, 60, 64)))
    }

    @Test
    fun prefersRootPositionOnTemplateTies() {
        // D-G-A is both Dsus4 (root D) and Gsus2/D (inverted G)
        assertEquals("Dsus4", ChordDetector.detect(listOf(62, 67, 69)))
        // C-E-G-A is both C6 (root C) and Am7/C (inverted Am7)
        assertEquals("C6", ChordDetector.detect(listOf(60, 64, 67, 69)))
        // With A in bass, it should report Am7
        assertEquals("Am7", ChordDetector.detect(listOf(57, 60, 64, 67)))
    }
}
