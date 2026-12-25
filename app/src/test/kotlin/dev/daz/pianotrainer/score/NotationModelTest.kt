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
        assertEquals(NoteVisualShape(NoteVisualDuration.EIGHTH, false, triplet = true), NoteDurationClassifier.classify(160, tpq))
        assertEquals(NoteVisualShape(NoteVisualDuration.QUARTER, false, triplet = true), NoteDurationClassifier.classify(320, tpq))
        assertEquals(NoteVisualShape(NoteVisualDuration.SIXTEENTH, false), NoteDurationClassifier.classify(120, tpq))
    }

    @Test
    fun crossStaffClefKeepsHandAssignmentWhilePreventingLedgerOverflow() {
        assertEquals(StaffClef.TREBLE, NotationMapper.chooseClef(76, HandAssignment.LEFT))  // E5 -> treble
        assertEquals(StaffClef.BASS, NotationMapper.chooseClef(60, HandAssignment.LEFT))    // C4 -> bass
        assertEquals(StaffClef.BASS, NotationMapper.chooseClef(48, HandAssignment.RIGHT))   // C3 -> bass
        assertEquals(StaffClef.TREBLE, NotationMapper.chooseClef(64, HandAssignment.RIGHT)) // E4 -> treble

        val highLeftPart = ScorePart(
            trackIndex = 0,
            name = "LH High",
            channels = setOf(0),
            isPercussion = false,
            notes = listOf(NoteEvent(79, 80, 0L, 480L, 0.0, 500.0, 0, 0)), // G5
            defaultHand = HandAssignment.LEFT,
        )
        val score = Score(
            title = "Cross-Staff Test",
            smfFormat = 1,
            ticksPerQuarter = 480,
            parts = listOf(highLeftPart),
            tempoChanges = TempoMap.build(emptyList(), 480),
            timeSignatures = listOf(TimeSigChange(0L, 4, 4)),
            keySignatures = listOf(KeySigChange(0L, 0, false)),
            totalTicks = 480L,
            durationMs = 500.0,
        )
        val note = NotationMapper.prepare(score).steps.first().notes.first()
        assertEquals(HandAssignment.LEFT, note.hand)
        assertEquals(StaffClef.TREBLE, note.clef)
    }

    @Test
    fun verticalLayoutExpandsForExtremeHighAndLowPitches() {
        val normal = SystemVerticalLayout.compute(emptyList())
        val extremeNote = StaffNote(
            event = NoteEvent(95, 80, 0L, 480L, 0.0, 500.0, 0, 0), // B6
            hand = HandAssignment.RIGHT,
            clef = StaffClef.TREBLE,
            spelled = NotationMapper.spellPitch(95, 0),
        )
        val lowNote = StaffNote(
            event = NoteEvent(34, 80, 0L, 480L, 0.0, 500.0, 0, 1), // Bb1
            hand = HandAssignment.LEFT,
            clef = StaffClef.BASS,
            spelled = NotationMapper.spellPitch(34, 0),
        )
        val expanded = SystemVerticalLayout.compute(
            listOf(PracticeStep(0, 0L, 1, 1.0, listOf(extremeNote, lowNote))),
        )
        assertTrue(expanded.topHeadroomSp > normal.topHeadroomSp)
        assertTrue(expanded.bottomHeadroomSp > normal.bottomHeadroomSp)
        assertTrue(expanded.totalHeightSp > normal.totalHeightSp)
    }

    @Test
    fun tracksMidMeasureAccidentalsAndShowsNaturalSign() {
        // In C major: F#4 (shows sharp), repeated F#4 (suppressed), F4 (shows natural), next bar F#4 (shows sharp again).
        val notes = listOf(
            NoteEvent(66, 80, 0L, 480L, 0.0, 500.0, 0, 0),    // F#4 bar 1
            NoteEvent(66, 80, 480L, 480L, 500.0, 500.0, 0, 0), // F#4 bar 1 (suppressed)
            NoteEvent(65, 80, 960L, 480L, 1000.0, 500.0, 0, 0), // F4 bar 1 (natural!)
            NoteEvent(66, 80, 1920L, 480L, 2000.0, 500.0, 0, 0), // F#4 bar 2 (sharp again)
        )
        val score = Score(
            title = "Accidentals Test",
            smfFormat = 1,
            ticksPerQuarter = 480,
            parts = listOf(ScorePart(0, "RH", setOf(0), false, notes, HandAssignment.RIGHT)),
            tempoChanges = TempoMap.build(emptyList(), 480),
            timeSignatures = listOf(TimeSigChange(0L, 4, 4)),
            keySignatures = listOf(KeySigChange(0L, 0, false)),
            totalTicks = 2400L,
            durationMs = 2500.0,
        )
        val steps = NotationMapper.prepare(score).steps
        assertEquals(4, steps.size)
        // Step 0: F#4 shows sharp
        assertEquals(1, steps[0].notes[0].spelled.accidental)
        assertTrue(steps[0].notes[0].spelled.showAccidental)
        // Step 1: repeated F#4 suppresses sharp
        assertFalse(steps[1].notes[0].spelled.showAccidental)
        // Step 2: F4 shows natural cancel
        assertEquals(0, steps[2].notes[0].spelled.accidental)
        assertTrue(steps[2].notes[0].spelled.showAccidental)
        // Step 3: new measure resets state, F#4 shows sharp again
        assertEquals(1, steps[3].notes[0].spelled.accidental)
        assertTrue(steps[3].notes[0].spelled.showAccidental)
    }

    @Test
    fun plansOctavaShiftsForExtremeRegisters() {
        val high = StaffNote(
            event = NoteEvent(95, 80, 0L, 480L, 0.0, 500.0, 0, 0), // B6
            hand = HandAssignment.RIGHT,
            clef = StaffClef.TREBLE,
            spelled = NotationMapper.spellPitch(95, 0),
        )
        val low = StaffNote(
            event = NoteEvent(34, 80, 0L, 480L, 0.0, 500.0, 0, 1), // Bb1
            hand = HandAssignment.LEFT,
            clef = StaffClef.BASS,
            spelled = NotationMapper.spellPitch(34, 0),
        )
        val shifts = NotationMapper.planOctavaShifts(
            listOf(PracticeStep(0, 0L, 1, 1.0, listOf(high, low))),
            measureNumber = 1,
        )
        assertEquals(-7, shifts[1 to StaffClef.TREBLE])
        assertEquals(7, shifts[1 to StaffClef.BASS])

        val mid = StaffNote(
            event = NoteEvent(64, 80, 0L, 480L, 0.0, 500.0, 0, 0), // E4
            hand = HandAssignment.RIGHT,
            clef = StaffClef.TREBLE,
            spelled = NotationMapper.spellPitch(64, 0),
        )
        assertTrue(NotationMapper.planOctavaShifts(listOf(PracticeStep(0, 0L, 1, 1.0, listOf(mid))), 1).isEmpty())
    }
}
