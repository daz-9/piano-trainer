package dev.daz.pianotrainer.score

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ChordDetectorTest {

    @Test
    fun detectsSingleNotesIntervalsAndChords() {
        assertNull(ChordDetector.detect(emptyList()))
        assertEquals("C", ChordDetector.detect(listOf(60)))
        assertEquals("Major 3rd", ChordDetector.detect(listOf(60, 64)))
        assertEquals("Perfect 5th", ChordDetector.detect(listOf(60, 67)))
        assertEquals("C", ChordDetector.detect(listOf(60, 64, 67)))
        assertEquals("C/E", ChordDetector.detect(listOf(52, 60, 67)))
        assertEquals("Am7", ChordDetector.detect(listOf(57, 60, 64, 67)))
        assertEquals("Cmaj7", ChordDetector.detect(listOf(60, 64, 67, 71)))
        assertEquals("G7", ChordDetector.detect(listOf(55, 59, 62, 65)))
        assertEquals("Dsus4", ChordDetector.detect(listOf(62, 67, 69)))
    }
}
