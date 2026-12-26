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

    @Test
    fun restPlannerHandlesFurEliseLeadingMidBarAndTrailingRests() {
        val tpq = 480
        val ts = TimeSigChange(0L, 3, 4)

        // Bar 1 (pickup): E5@960 (dur 227), D#5@1200 (dur 227) -> leading HALF rest at tick 0 in treble, whole rest in bass.
        val bar1 = MeasureInfo(1, 0L, 1440L, ts)
        val b1Steps = listOf(
            PracticeStep(0, 960L, 1, 3.0, listOf(StaffNote(NoteEvent(76, 80, 960L, 227L, 0.0, 200.0, 0, 0), HandAssignment.RIGHT, StaffClef.TREBLE, NotationMapper.spellPitch(76, 0)))),
            PracticeStep(1, 1200L, 1, 3.5, listOf(StaffNote(NoteEvent(75, 80, 1200L, 227L, 0.0, 200.0, 0, 0), HandAssignment.RIGHT, StaffClef.TREBLE, NotationMapper.spellPitch(75, 0)))),
        )
        val b1Treble = MeasureRestPlanner.planForMeasure(bar1, b1Steps, StaffClef.TREBLE, tpq)
        assertEquals(1, b1Treble.size)
        assertEquals(0L, b1Treble[0].startTick)
        assertEquals(NoteVisualDuration.HALF, b1Treble[0].duration)
        val b1Bass = MeasureRestPlanner.planForMeasure(bar1, b1Steps, StaffClef.BASS, tpq)
        assertEquals(1, b1Bass.size)
        assertTrue(b1Bass[0].isWholeMeasure)

        // Bar 3: RH A4@2880(455), C4@3600(227), E4@3840(227), A4@4080(227); LH A3@2880(911)
        // -> Treble has 1 EIGHTH rest at 3360; Bass has 1 QUARTER rest at 3840.
        val bar3 = MeasureInfo(3, 2880L, 1440L, ts)
        val b3Steps = listOf(
            PracticeStep(
                0, 2880L, 3, 1.0,
                listOf(
                    StaffNote(NoteEvent(69, 80, 2880L, 455L, 0.0, 400.0, 0, 0), HandAssignment.RIGHT, StaffClef.TREBLE, NotationMapper.spellPitch(69, 0)),
                    StaffNote(NoteEvent(57, 80, 2880L, 911L, 0.0, 800.0, 0, 1), HandAssignment.LEFT, StaffClef.BASS, NotationMapper.spellPitch(57, 0)),
                ),
            ),
            PracticeStep(1, 3600L, 3, 2.5, listOf(StaffNote(NoteEvent(60, 80, 3600L, 227L, 0.0, 200.0, 0, 0), HandAssignment.RIGHT, StaffClef.TREBLE, NotationMapper.spellPitch(60, 0)))),
            PracticeStep(2, 3840L, 3, 3.0, listOf(StaffNote(NoteEvent(64, 80, 3840L, 227L, 0.0, 200.0, 0, 0), HandAssignment.RIGHT, StaffClef.TREBLE, NotationMapper.spellPitch(64, 0)))),
            PracticeStep(3, 4080L, 3, 3.5, listOf(StaffNote(NoteEvent(69, 80, 4080L, 227L, 0.0, 200.0, 0, 0), HandAssignment.RIGHT, StaffClef.TREBLE, NotationMapper.spellPitch(69, 0)))),
        )
        val b3Treble = MeasureRestPlanner.planForMeasure(bar3, b3Steps, StaffClef.TREBLE, tpq)
        assertEquals(1, b3Treble.size)
        assertEquals(3360L, b3Treble[0].startTick)
        assertEquals(NoteVisualDuration.EIGHTH, b3Treble[0].duration)

        val b3Bass = MeasureRestPlanner.planForMeasure(bar3, b3Steps, StaffClef.BASS, tpq)
        assertEquals(1, b3Bass.size)
        assertEquals(3840L, b3Bass[0].startTick)
        assertEquals(NoteVisualDuration.QUARTER, b3Bass[0].duration)
    }

    @Test
    fun musicXmlPickupMeasurePreservesSubsequentBarlines() {
        val xml = """
            <?xml version="1.0" encoding="UTF-8"?>
            <score-partwise version="3.1">
              <part-list><score-part id="P1"><part-name>Piano</part-name></score-part></part-list>
              <part id="P1">
                <measure number="0" implicit="yes">
                  <attributes><divisions>1</divisions><time><beats>3</beats><beat-type>4</beat-type></time></attributes>
                  <note><pitch><step>E</step><octave>5</octave></pitch><duration>1</duration><staff>1</staff></note>
                </measure>
                <measure number="1">
                  <note><pitch><step>A</step><octave>4</octave></pitch><duration>3</duration><staff>1</staff></note>
                </measure>
              </part>
            </score-partwise>
        """.trimIndent()
        val score = MusicXmlImporter.import(xml.toByteArray(), isCompressedMxl = false)
        val prepared = NotationMapper.prepare(score)
        assertEquals(2, prepared.measures.size)
        assertEquals(0, prepared.measures[0].number)
        assertEquals(480L, prepared.measures[0].lengthTicks)
        assertEquals(1, prepared.measures[1].number)
        assertEquals(480L, prepared.measures[1].startTick)
        assertEquals(1440L, prepared.measures[1].lengthTicks)
        assertEquals(0, prepared.steps[0].measureNumber)
        assertEquals(1, prepared.steps[1].measureNumber)
    }

    @Test
    fun chordNoteheadOffsetsDisplaceSecondsAndClusters() {
        // Third (C4=28, E4=30): no offset
        assertTrue(NotationMapper.computeChordNoteheadOffsets(listOf(28, 30), stemUp = true).isEmpty())

        // Second (C4=28, D4=29) stem up: upper note shifts +1 (right)
        val up = NotationMapper.computeChordNoteheadOffsets(listOf(28, 29), stemUp = true)
        assertEquals(mapOf(29 to 1f), up)

        // Second (C4=28, D4=29) stem down: lower note shifts -1 (left)
        val down = NotationMapper.computeChordNoteheadOffsets(listOf(28, 29), stemUp = false)
        assertEquals(mapOf(28 to -1f), down)

        // Three-note cluster (C4=28, D4=29, E4=30) stem up: only middle note (D4) shifts right
        val cluster = NotationMapper.computeChordNoteheadOffsets(listOf(28, 29, 30), stemUp = true)
        assertEquals(mapOf(29 to 1f), cluster)
    }
}
