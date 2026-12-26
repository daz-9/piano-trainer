package dev.daz.pianotrainer.score

import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class MusicXmlImporterTest {

    private val sampleXml = """
        <?xml version="1.0" encoding="UTF-8"?>
        <score-partwise version="4.0">
          <work><work-title>Finger Study</work-title></work>
          <part-list><score-part id="P1"><part-name>Piano</part-name></score-part></part-list>
          <part id="P1">
            <measure number="1">
              <attributes>
                <divisions>1</divisions>
                <key><fifths>1</fifths><mode>major</mode></key>
                <time><beats>4</beats><beat-type>4</beat-type></time>
                <staves>2</staves>
              </attributes>
              <direction><direction-type><dynamics><mf/></dynamics></direction-type><sound tempo="96"/></direction>
              <note>
                <pitch><step>F</step><alter>1</alter><octave>4</octave></pitch>
                <duration>2</duration>
                <staff>1</staff>
                <notations><technical><fingering>3</fingering></technical></notations>
              </note>
              <note>
                <chord/>
                <pitch><step>A</step><octave>4</octave></pitch>
                <duration>2</duration>
                <staff>1</staff>
                <notations><technical><fingering>5</fingering></technical></notations>
              </note>
              <backup><duration>2</duration></backup>
              <note>
                <pitch><step>D</step><octave>3</octave></pitch>
                <duration>2</duration>
                <staff>2</staff>
                <notations><technical><fingering>5</fingering></technical></notations>
              </note>
            </measure>
          </part>
        </score-partwise>
    """.trimIndent()

    @Test
    fun parsesMusicXmlStavesChordsTempoAndFingerings() {
        val score = MusicXmlImporter.import(sampleXml.toByteArray(Charsets.UTF_8), isCompressedMxl = false)

        assertEquals("Finger Study", score.title)
        assertEquals(96.0, score.initialBpm, 0.1)
        assertEquals(1, score.dynamics.size)
        assertEquals("mf", score.dynamics[0].label)
        assertEquals(1, score.initialKeySignature.sharpsFlats)
        assertEquals(4, score.initialTimeSignature.numerator)
        assertEquals(2, score.parts.size)

        val rh = score.parts[0]
        val lh = score.parts[1]
        assertEquals(HandAssignment.RIGHT, rh.defaultHand)
        assertEquals(HandAssignment.LEFT, lh.defaultHand)

        assertEquals(2, rh.notes.size)
        assertEquals(66, rh.notes[0].pitch) // F#4
        assertEquals(3, rh.notes[0].fingering)
        assertEquals(69, rh.notes[1].pitch) // A4
        assertEquals(5, rh.notes[1].fingering)
        assertEquals(0L, rh.notes[0].startTick)
        assertEquals(0L, rh.notes[1].startTick) // chord shares startTick

        assertEquals(1, lh.notes.size)
        assertEquals(50, lh.notes[0].pitch) // D3
        assertEquals(5, lh.notes[0].fingering)
        assertEquals(0L, lh.notes[0].startTick) // backup restored tick to 0
    }

    @Test
    fun extractsRootScoreFromCompressedMxl() {
        val container = """
            <?xml version="1.0" encoding="UTF-8"?>
            <container><rootfiles><rootfile full-path="score.musicxml"/></rootfiles></container>
        """.trimIndent()

        val baos = ByteArrayOutputStream()
        ZipOutputStream(baos).use { zos ->
            zos.putNextEntry(ZipEntry("META-INF/container.xml"))
            zos.write(container.toByteArray(Charsets.UTF_8))
            zos.closeEntry()

            zos.putNextEntry(ZipEntry("score.musicxml"))
            zos.write(sampleXml.toByteArray(Charsets.UTF_8))
            zos.closeEntry()
        }

        val score = MusicXmlImporter.import(baos.toByteArray(), isCompressedMxl = true)
        assertEquals("Finger Study", score.title)
        assertEquals(3, score.parts[0].notes[0].fingering)
    }

    @Test
    fun parsesTiesAndSlursFromMusicXml() {
        val xml = """
            <?xml version="1.0" encoding="UTF-8"?>
            <score-partwise version="4.0">
              <part-list><score-part id="P1"><part-name>Piano</part-name></score-part></part-list>
              <part id="P1">
                <measure number="1">
                  <attributes><divisions>1</divisions><time><beats>4</beats><beat-type>4</beat-type></time></attributes>
                  <note>
                    <pitch><step>C</step><octave>4</octave></pitch>
                    <duration>1</duration><staff>1</staff>
                    <tie type="start"/>
                    <notations><slur type="start"/></notations>
                  </note>
                  <note>
                    <pitch><step>C</step><octave>4</octave></pitch>
                    <duration>1</duration><staff>1</staff>
                    <tie type="stop"/>
                  </note>
                  <note>
                    <pitch><step>E</step><octave>4</octave></pitch>
                    <duration>1</duration><staff>1</staff>
                    <notations><slur type="stop"/></notations>
                  </note>
                </measure>
              </part>
            </score-partwise>
        """.trimIndent()
        val score = MusicXmlImporter.import(xml.toByteArray(Charsets.UTF_8), isCompressedMxl = false)
        val notes = score.parts[0].notes
        assertEquals(2, notes.size) // tied continuation skipped
        assertEquals(true, notes[0].tieStart)
        assertEquals(true, notes[0].slurStart)
        assertEquals(true, notes[1].slurEnd)
    }

    @Test
    fun parsesPedalAndHairpinWedgeMarkings() {
        val xml = """
            <?xml version="1.0" encoding="UTF-8"?>
            <score-partwise version="4.0">
              <part-list><score-part id="P1"><part-name>Piano</part-name></score-part></part-list>
              <part id="P1">
                <measure number="1">
                  <attributes><divisions>1</divisions><time><beats>4</beats><beat-type>4</beat-type></time></attributes>
                  <direction><direction-type><pedal type="start"/></direction-type></direction>
                  <direction><direction-type><wedge type="crescendo"/></direction-type></direction>
                  <note><pitch><step>C</step><octave>4</octave></pitch><duration>2</duration><staff>1</staff></note>
                  <direction><direction-type><wedge type="stop"/></direction-type></direction>
                  <direction><direction-type><pedal type="stop"/></direction-type></direction>
                  <note><pitch><step>E</step><octave>4</octave></pitch><duration>2</duration><staff>1</staff></note>
                </measure>
              </part>
            </score-partwise>
        """.trimIndent()
        val score = MusicXmlImporter.import(xml.toByteArray(Charsets.UTF_8), isCompressedMxl = false)
        assertEquals(2, score.pedalMarkings.size)
        assertEquals(true, score.pedalMarkings[0].isDown)
        assertEquals(false, score.pedalMarkings[1].isDown)
        assertEquals(1, score.hairpins.size)
        assertEquals(true, score.hairpins[0].isCrescendo)
        assertEquals(0L, score.hairpins[0].startTick)
        assertEquals(960L, score.hairpins[0].endTick)
    }

    @Test
    fun parsesStaccatoAccentAndFermataArticulations() {
        val xml = """
            <?xml version="1.0" encoding="UTF-8"?>
            <score-partwise version="4.0">
              <part-list><score-part id="P1"><part-name>Piano</part-name></score-part></part-list>
              <part id="P1">
                <measure number="1">
                  <attributes><divisions>1</divisions><time><beats>4</beats><beat-type>4</beat-type></time></attributes>
                  <note>
                    <pitch><step>C</step><octave>5</octave></pitch>
                    <duration>1</duration><staff>1</staff>
                    <notations>
                      <articulations><staccato/><accent/></articulations>
                      <fermata/>
                    </notations>
                  </note>
                </measure>
              </part>
            </score-partwise>
        """.trimIndent()
        val score = MusicXmlImporter.import(xml.toByteArray(Charsets.UTF_8), isCompressedMxl = false)
        val n = score.parts[0].notes[0]
        assertEquals(true, n.staccato)
        assertEquals(true, n.accent)
        assertEquals(true, n.fermata)
    }

    @Test
    fun parsesRepeatBarlinesAndVoltaEndings() {
        val xml = """
            <?xml version="1.0" encoding="UTF-8"?>
            <score-partwise version="4.0">
              <part-list><score-part id="P1"><part-name>Piano</part-name></score-part></part-list>
              <part id="P1">
                <measure number="1">
                  <attributes><divisions>1</divisions><time><beats>4</beats><beat-type>4</beat-type></time></attributes>
                  <barline location="left"><repeat direction="forward"/></barline>
                  <note><pitch><step>C</step><octave>4</octave></pitch><duration>4</duration><staff>1</staff></note>
                </measure>
                <measure number="2">
                  <barline location="left"><ending number="1" type="start"/></barline>
                  <note><pitch><step>D</step><octave>4</octave></pitch><duration>4</duration><staff>1</staff></note>
                  <barline location="right"><ending number="1" type="stop"/><repeat direction="backward"/></barline>
                </measure>
                <measure number="3">
                  <barline location="left"><ending number="2" type="start"/></barline>
                  <note><pitch><step>E</step><octave>4</octave></pitch><duration>4</duration><staff>1</staff></note>
                  <barline location="right"><ending number="2" type="discontinue"/></barline>
                </measure>
              </part>
            </score-partwise>
        """.trimIndent()
        val score = MusicXmlImporter.import(xml.toByteArray(Charsets.UTF_8), isCompressedMxl = false)
        assertEquals(3, score.repeatInfos.size)
        assertEquals(true, score.repeatInfos[0].repeatStart)
        assertEquals("1.", score.repeatInfos[1].voltaLabel)
        assertEquals(true, score.repeatInfos[1].repeatEnd)
        assertEquals("2.", score.repeatInfos[2].voltaLabel)
    }

    @Test
    fun parsesVoicesGraceNotesAndOrnaments() {
        val xml = """
            <?xml version="1.0" encoding="UTF-8"?>
            <score-partwise version="4.0">
              <part-list><score-part id="P1"><part-name>Piano</part-name></score-part></part-list>
              <part id="P1">
                <measure number="1">
                  <attributes><divisions>1</divisions><time><beats>4</beats><beat-type>4</beat-type></time></attributes>
                  <note>
                    <grace/>
                    <pitch><step>F</step><octave>5</octave></pitch>
                    <voice>1</voice><staff>1</staff>
                  </note>
                  <note>
                    <pitch><step>E</step><octave>5</octave></pitch>
                    <duration>2</duration><voice>1</voice><staff>1</staff>
                    <notations><ornaments><trill-mark/></ornaments></notations>
                  </note>
                  <backup><duration>2</duration></backup>
                  <note>
                    <pitch><step>C</step><octave>4</octave></pitch>
                    <duration>2</duration><voice>2</voice><staff>1</staff>
                    <notations><ornaments><mordent/></ornaments></notations>
                  </note>
                </measure>
              </part>
            </score-partwise>
        """.trimIndent()
        val score = MusicXmlImporter.import(xml.toByteArray(Charsets.UTF_8), isCompressedMxl = false)
        val notes = score.parts[0].notes
        assertEquals(3, notes.size)
        assertEquals(true, notes.any { it.isGrace && it.pitch == 77 })
        assertEquals(true, notes.any { it.trill && it.voice == 1 })
        assertEquals(true, notes.any { it.mordent && it.voice == 2 })
    }
}
