package dev.daz.pianotrainer.score

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NotationModelTest {

    @Test
    fun spellsSharpsAndSuppressesKeySignatureAccidentals() {
        // In G major (+1 sharp on F), F#4 (66) should NOT show an accidental, while F4 (65) shows natural.
        val fSharpInG = NotationMapper.spellPitch(66, sharpsFlats = 1)
        assertEquals(31, fSharpInG.diatonicIndex) // F4 = 4*7 + 3
        assertEquals(1, fSharpInG.accidental)
        assertFalse(fSharpInG.showAccidental)

        // In C major (0), F#4 DOES show a sharp accidental.
        val fSharpInC = NotationMapper.spellPitch(66, sharpsFlats = 0)
        assertTrue(fSharpInC.showAccidental)

        // In F major (-1 flat on B), Bb3 (58) uses flat spelling and hides the accidental.
        val bFlatInF = NotationMapper.spellPitch(58, sharpsFlats = -1)
        assertEquals(27, bFlatInF.diatonicIndex) // B3 = 3*7 + 6
        assertEquals(-1, bFlatInF.accidental)
        assertFalse(bFlatInF.showAccidental)
    }

    @Test
    fun computesLedgerLinesForMiddleCAndHighNotes() {
        // Middle C (C4 = diatonic 28) needs 1 ledger line below treble staff (bottom=30).
        assertEquals(listOf(28), NotationMapper.ledgerLinePositions(28, StaffClef.TREBLE))
        // E4 (30) sits on bottom line -> no ledger lines.
        assertTrue(NotationMapper.ledgerLinePositions(30, StaffClef.TREBLE).isEmpty())
        // C4 (28) on bass staff (top=26) needs 1 ledger line above.
        assertEquals(listOf(28), NotationMapper.ledgerLinePositions(28, StaffClef.BASS))
    }

    @Test
    fun practiceEngineTracksWrongNotesAndAdvancesOnCorrectChord() {
        val sample = SampleScoreFactory.buildOdeToJoy()
        val prepared = NotationMapper.prepare(sample)
        val engine = PracticeEngine(prepared)

        val initial = engine.snapshot()
        // First step of Ode to Joy has RH E4 (64) + LH C3 (48) simultaneously.
        assertEquals(setOf(48, 64), initial.expectedPitches)

        // Pressing a wrong note (62) surfaces it in wrongPitches without advancing.
        val afterWrong = engine.onNoteOn(62)
        assertEquals(0, afterWrong.stepIndex)
        assertEquals(setOf(62), afterWrong.wrongPitches)
        engine.onNoteOff(62)

        // Pressing both expected notes advances to step 1.
        val partial = engine.onNoteOn(48)
        assertEquals(0, partial.stepIndex)
        assertEquals(setOf(48), partial.matchedPitches)

        val advanced = engine.onNoteOn(64)
        assertEquals(1, advanced.stepIndex)
        // Keys still held from step 0 must NOT be flagged as wrong on step 1!
        assertTrue(advanced.wrongPitches.isEmpty())

        // Pressing a brand-new wrong key DOES get flagged.
        val realWrong = engine.onNoteOn(61)
        assertEquals(setOf(61), realWrong.wrongPitches)
    }

    @Test
    fun practiceEngineHandFilterSeparatesRightHandOnly() {
        val sample = SampleScoreFactory.buildOdeToJoy()
        val prepared = NotationMapper.prepare(sample)
        val engine = PracticeEngine(prepared, PracticeHandFilter.RIGHT)

        assertEquals(15, engine.steps().size)
        assertEquals(setOf(64), engine.snapshot().expectedPitches)
    }

    @Test
    fun classifiesNoteDurationsAndDots() {
        val tpq = 480
        assertEquals(NoteVisualShape(NoteVisualDuration.WHOLE, false), NoteDurationClassifier.classify(1920, tpq))
        assertEquals(NoteVisualShape(NoteVisualDuration.HALF, true), NoteDurationClassifier.classify(1440, tpq))
        assertEquals(NoteVisualShape(NoteVisualDuration.HALF, false), NoteDurationClassifier.classify(960, tpq))
        assertEquals(NoteVisualShape(NoteVisualDuration.QUARTER, true), NoteDurationClassifier.classify(720, tpq))
        assertEquals(NoteVisualShape(NoteVisualDuration.QUARTER, false), NoteDurationClassifier.classify(480, tpq))
        assertEquals(NoteVisualShape(NoteVisualDuration.EIGHTH, false), NoteDurationClassifier.classify(240, tpq))
        assertEquals(NoteVisualShape(NoteVisualDuration.SIXTEENTH, false), NoteDurationClassifier.classify(120, tpq))
    }
}
