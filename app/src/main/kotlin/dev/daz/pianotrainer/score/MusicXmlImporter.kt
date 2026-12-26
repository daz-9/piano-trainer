package dev.daz.pianotrainer.score

import org.w3c.dom.Element
import org.w3c.dom.Node
import java.io.ByteArrayInputStream
import java.util.zip.ZipInputStream
import javax.xml.parsers.DocumentBuilderFactory

/**
 * Pure-Kotlin MusicXML (.musicxml, .xml) and compressed MXL (.mxl) importer.
 * Extracts exact staff assignments (1 = RH/treble, 2 = LH/bass), key/time signatures,
 * tempo (<sound tempo="..."/>), chords (<chord/>), <backup>/<forward>, and engraved
 * <fingering> numbers (1–5) into our internal Score model.
 */
object MusicXmlImporter {
    private const val TARGET_TPQ = 480

    private data class RawNote(
        val pitch: Int,
        val startTick: Long,
        val durationTicks: Long,
        val staff: Int,
        val fingering: Int?,
        val tieStart: Boolean,
        val tieStop: Boolean,
        val slurStart: Boolean,
        val slurEnd: Boolean,
        val staccato: Boolean = false,
        val accent: Boolean = false,
        val fermata: Boolean = false,
        val voice: Int = 1,
        val isGrace: Boolean = false,
        val trill: Boolean = false,
        val mordent: Boolean = false,
    )

    fun import(
        bytes: ByteArray,
        isCompressedMxl: Boolean,
        fallbackTitle: String = "Untitled Score",
    ): Score {
        val xmlBytes = if (isCompressedMxl || looksLikeZip(bytes)) {
            extractRootXmlFromMxl(bytes)
        } else {
            bytes
        }
        return parseXml(xmlBytes, fallbackTitle)
    }

    private fun looksLikeZip(bytes: ByteArray): Boolean =
        bytes.size >= 4 && bytes[0] == 0x50.toByte() && bytes[1] == 0x4B.toByte()

    private fun extractRootXmlFromMxl(bytes: ByteArray): ByteArray {
        val entries = LinkedHashMap<String, ByteArray>()
        ZipInputStream(ByteArrayInputStream(bytes)).use { zis ->
            var entry = zis.nextEntry
            while (entry != null) {
                if (!entry.isDirectory) {
                    entries[entry.name] = zis.readBytes()
                }
                zis.closeEntry()
                entry = zis.nextEntry
            }
        }

        // Standard MXL points to the score rootfile via META-INF/container.xml
        val containerBytes = entries["META-INF/container.xml"]
        if (containerBytes != null) {
            val doc = newDocBuilder().parse(ByteArrayInputStream(containerBytes))
            val rootfiles = doc.getElementsByTagName("rootfile")
            if (rootfiles.length > 0) {
                val fullPath = (rootfiles.item(0) as? Element)?.getAttribute("full-path")
                if (!fullPath.isNullOrBlank() && entries.containsKey(fullPath)) {
                    return entries.getValue(fullPath)
                }
            }
        }

        // Fallback: first non-container XML file inside the archive.
        return entries.entries.firstOrNull { (name, _) ->
            !name.startsWith("META-INF/") && (name.endsWith(".musicxml", true) || name.endsWith(".xml", true))
        }?.value ?: error("MXL archive does not contain a MusicXML score file")
    }

    private fun parseXml(xmlBytes: ByteArray, fallbackTitle: String): Score {
        val doc = newDocBuilder().parse(ByteArrayInputStream(xmlBytes))
        doc.documentElement.normalize()

        val title = childElements(doc.documentElement, "work").firstOrNull()
            ?.let { textOfFirst(it, "work-title") }
            ?: textOfFirst(doc.documentElement, "movement-title")
            ?: fallbackTitle

        val rawTempos = mutableListOf<Pair<Long, Int>>()
        val timeSignatures = mutableListOf<TimeSigChange>()
        val keySignatures = mutableListOf<KeySigChange>()
        val dynamics = mutableListOf<DynamicMarking>()
        val pedalMarkings = mutableListOf<PedalMarking>()
        val hairpins = mutableListOf<HairpinMarking>()
        val measureBoundaries = mutableListOf<MeasureBoundary>()
        val repeatInfos = mutableListOf<MeasureRepeatInfo>()
        var openWedge: Pair<Long, Boolean>? = null // (startTick, isCrescendo)
        val notesByStaff = LinkedHashMap<Int, MutableList<RawNote>>()
        var maxTick = 0L

        val parts = childElements(doc.documentElement, "part")
        // Track tempo/meter/key from the first part (canonical in piano grand-staff scores).
        parts.forEachIndexed { partIdx, partEl ->
            var divisions = 1
            var cursorTick = 0L
            var lastNoteStartTick = 0L

            var measureSeq = 0
            var activeVoltaLabel: String? = null
            for (measureEl in childElements(partEl, "measure")) {
                val measureStartTick = cursorTick
                var measureMaxTick = cursorTick
                var mRepeatStart = false
                var mRepeatEnd = false
                var mVoltaStart = false
                var mVoltaEnd = false
                var mVoltaLabel: String? = activeVoltaLabel
                for (child in childElements(measureEl)) {
                    when (child.tagName) {
                        "barline" -> if (partIdx == 0) {
                            for (rep in childElements(child, "repeat")) {
                                when (rep.getAttribute("direction").lowercase()) {
                                    "forward" -> mRepeatStart = true
                                    "backward" -> mRepeatEnd = true
                                }
                            }
                            for (ending in childElements(child, "ending")) {
                                val type = ending.getAttribute("type").lowercase()
                                val numAttr = ending.getAttribute("number").trim()
                                val text = ending.textContent?.trim()?.takeIf { it.isNotEmpty() }
                                val label = text ?: if (numAttr.isNotEmpty()) "$numAttr." else "1."
                                when (type) {
                                    "start" -> {
                                        activeVoltaLabel = label
                                        mVoltaLabel = label
                                        mVoltaStart = true
                                    }
                                    "stop", "discontinue" -> {
                                        mVoltaEnd = true
                                        activeVoltaLabel = null
                                    }
                                }
                            }
                        }
                        "attributes" -> {
                            textOfFirst(child, "divisions")?.toIntOrNull()?.takeIf { it > 0 }?.let {
                                divisions = it
                            }
                            if (partIdx == 0) {
                                childElements(child, "key").firstOrNull()?.let { keyEl ->
                                    val fifths = textOfFirst(keyEl, "fifths")?.toIntOrNull()?.coerceIn(-7, 7) ?: 0
                                    val mode = textOfFirst(keyEl, "mode")?.lowercase() ?: "major"
                                    keySignatures.add(KeySigChange(cursorTick, fifths, mode == "minor"))
                                }
                                childElements(child, "time").firstOrNull()?.let { timeEl ->
                                    val beats = textOfFirst(timeEl, "beats")?.toIntOrNull() ?: 4
                                    val beatType = textOfFirst(timeEl, "beat-type")?.toIntOrNull() ?: 4
                                    timeSignatures.add(TimeSigChange(cursorTick, beats, beatType))
                                }
                            }
                        }

                        "direction" -> {
                            if (partIdx == 0) {
                                childElements(child, "sound").firstOrNull()
                                    ?.getAttribute("tempo")
                                    ?.toDoubleOrNull()
                                    ?.takeIf { it > 0 }
                                    ?.let { bpm ->
                                        val usPerQuarter = (60_000_000.0 / bpm).toInt().coerceAtLeast(1)
                                        rawTempos.add(cursorTick to usPerQuarter)
                                    }
                                for (dirType in childElements(child, "direction-type")) {
                                    for (dynEl in childElements(dirType, "dynamics")) {
                                        val firstDyn = childElements(dynEl).firstOrNull()?.tagName
                                        if (!firstDyn.isNullOrBlank() && firstDyn != "other-dynamics") {
                                            dynamics.add(DynamicMarking(tick = cursorTick, label = firstDyn))
                                        }
                                    }
                                    for (pedalEl in childElements(dirType, "pedal")) {
                                        when (pedalEl.getAttribute("type").lowercase()) {
                                            "start" -> pedalMarkings.add(PedalMarking(tick = cursorTick, isDown = true))
                                            "stop" -> pedalMarkings.add(PedalMarking(tick = cursorTick, isDown = false))
                                            "change" -> {
                                                pedalMarkings.add(PedalMarking(tick = cursorTick, isDown = false))
                                                pedalMarkings.add(PedalMarking(tick = cursorTick, isDown = true))
                                            }
                                        }
                                    }
                                    for (wedgeEl in childElements(dirType, "wedge")) {
                                        when (wedgeEl.getAttribute("type").lowercase()) {
                                            "crescendo" -> {
                                                openWedge?.let { (st, cresc) ->
                                                    if (cursorTick > st) hairpins.add(HairpinMarking(st, cursorTick, cresc))
                                                }
                                                openWedge = cursorTick to true
                                            }
                                            "diminuendo" -> {
                                                openWedge?.let { (st, cresc) ->
                                                    if (cursorTick > st) hairpins.add(HairpinMarking(st, cursorTick, cresc))
                                                }
                                                openWedge = cursorTick to false
                                            }
                                            "stop" -> {
                                                openWedge?.let { (st, cresc) ->
                                                    if (cursorTick > st) hairpins.add(HairpinMarking(st, cursorTick, cresc))
                                                }
                                                openWedge = null
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        "sound" -> {
                            if (partIdx == 0) {
                                child.getAttribute("tempo").toDoubleOrNull()?.takeIf { it > 0 }?.let { bpm ->
                                    rawTempos.add(cursorTick to (60_000_000.0 / bpm).toInt().coerceAtLeast(1))
                                }
                            }
                        }

                        "backup" -> {
                            val rawDur = textOfFirst(child, "duration")?.toLongOrNull() ?: 0L
                            cursorTick = (cursorTick - toTargetTicks(rawDur, divisions)).coerceAtLeast(measureStartTick)
                        }

                        "forward" -> {
                            val rawDur = textOfFirst(child, "duration")?.toLongOrNull() ?: 0L
                            cursorTick += toTargetTicks(rawDur, divisions)
                            if (cursorTick > measureMaxTick) measureMaxTick = cursorTick
                            if (cursorTick > maxTick) maxTick = cursorTick
                        }

                        "note" -> {
                            val rawDur = textOfFirst(child, "duration")?.toLongOrNull() ?: 0L
                            val durTicks = toTargetTicks(rawDur, divisions)
                            val isChord = childElements(child, "chord").isNotEmpty()
                            val isRest = childElements(child, "rest").isNotEmpty()
                            val isGrace = childElements(child, "grace").isNotEmpty()

                            val startTick = if (isChord) lastNoteStartTick else cursorTick
                            if (!isChord && !isGrace) {
                                lastNoteStartTick = cursorTick
                                cursorTick += durTicks
                            }
                            if (cursorTick > measureMaxTick) measureMaxTick = cursorTick
                            if (cursorTick > maxTick) maxTick = cursorTick

                            if (!isRest && (durTicks > 0L || isGrace)) {
                                val pitchEl = childElements(child, "pitch").firstOrNull()
                                val midiPitch = pitchEl?.let { computeMidiPitch(it) }
                                if (midiPitch != null) {
                                    val staffNum = textOfFirst(child, "staff")?.toIntOrNull()
                                        ?: (if (parts.size > 1) partIdx + 1 else if (midiPitch < 60) 2 else 1)
                                    val voiceNum = textOfFirst(child, "voice")?.toIntOrNull()?.coerceAtLeast(1) ?: 1
                                    val fingering = extractFingering(child)
                                    val tieStart = childElements(child, "tie").any { it.getAttribute("type") == "start" }
                                    val tieStop = childElements(child, "tie").any { it.getAttribute("type") == "stop" }
                                    val (slurStart, slurEnd) = extractSlurFlags(child)
                                    val (staccato, accent, fermata) = extractArticulations(child)
                                    val (trill, mordent) = extractOrnaments(child)
                                    notesByStaff.getOrPut(staffNum) { mutableListOf() }.add(
                                        RawNote(
                                            pitch = midiPitch,
                                            startTick = startTick,
                                            durationTicks = if (isGrace) (TARGET_TPQ / 8L) else durTicks,
                                            staff = staffNum,
                                            fingering = fingering,
                                            tieStart = tieStart,
                                            tieStop = tieStop,
                                            slurStart = slurStart,
                                            slurEnd = slurEnd,
                                            staccato = staccato,
                                            accent = accent,
                                            fermata = fermata,
                                            voice = voiceNum,
                                            isGrace = isGrace,
                                            trill = trill,
                                            mordent = mordent,
                                        ),
                                    )
                                }
                            }
                        }
                    }
                }
                cursorTick = measureMaxTick
                if (partIdx == 0 && measureMaxTick > measureStartTick) {
                    measureSeq++
                    val rawNum = measureEl.getAttribute("number").toIntOrNull()
                    val num = if (rawNum != null && rawNum >= 0) rawNum else measureSeq
                    measureBoundaries.add(
                        MeasureBoundary(
                            number = num,
                            startTick = measureStartTick,
                            lengthTicks = measureMaxTick - measureStartTick,
                        ),
                    )
                    if (mRepeatStart || mRepeatEnd || mVoltaLabel != null) {
                        repeatInfos.add(
                            MeasureRepeatInfo(
                                measureNumber = num,
                                repeatStart = mRepeatStart,
                                repeatEnd = mRepeatEnd,
                                voltaLabel = mVoltaLabel,
                                voltaStart = mVoltaStart,
                                voltaEnd = mVoltaEnd,
                            ),
                        )
                    }
                }
            }
        }

        val tempoChanges = TempoMap.build(rawTempos, TARGET_TPQ)
        val scoreParts = notesByStaff.toSortedMap().entries.mapIndexed { idx, (staffNum, rawNotes) ->
            // Skip tied continuation noteheads so wait-for-note doesn't ask to re-strike a tied note.
            val playable = rawNotes
                .filterNot { it.tieStop }
                .sortedWith(compareBy<RawNote> { it.startTick }.thenBy { it.pitch })

            val events = playable.map { rn ->
                val startMs = TempoMap.tickToMs(rn.startTick, tempoChanges, TARGET_TPQ)
                val endMs = TempoMap.tickToMs(rn.startTick + rn.durationTicks, tempoChanges, TARGET_TPQ)
                NoteEvent(
                    pitch = rn.pitch,
                    velocity = 82,
                    startTick = rn.startTick,
                    durationTicks = rn.durationTicks,
                    startMs = startMs,
                    durationMs = (endMs - startMs).coerceAtLeast(1.0),
                    channel = idx,
                    trackIndex = idx,
                    fingering = rn.fingering,
                    tieStart = rn.tieStart,
                    slurStart = rn.slurStart,
                    slurEnd = rn.slurEnd,
                    staccato = rn.staccato,
                    accent = rn.accent,
                    fermata = rn.fermata,
                    voice = rn.voice,
                    isGrace = rn.isGrace,
                    trill = rn.trill,
                    mordent = rn.mordent,
                )
            }
            val hand = if (staffNum >= 2) HandAssignment.LEFT else HandAssignment.RIGHT
            val name = if (staffNum == 1) "Right Hand (Staff 1)" else if (staffNum == 2) "Left Hand (Staff 2)" else "Staff $staffNum"
            ScorePart(
                trackIndex = idx,
                name = name,
                channels = setOf(idx),
                isPercussion = false,
                notes = events,
                defaultHand = hand,
            )
        }.filter { it.notes.isNotEmpty() }

        // Close any trailing open hairpin wedge cleanly at end of score.
        openWedge?.let { (st, cresc) ->
            if (maxTick > st) hairpins.add(HairpinMarking(st, maxTick, cresc))
        }

        return Score(
            title = title.trim().ifBlank { fallbackTitle },
            smfFormat = 1,
            ticksPerQuarter = TARGET_TPQ,
            parts = scoreParts,
            tempoChanges = tempoChanges,
            timeSignatures = timeSignatures.sortedBy { it.tick }.ifEmpty { listOf(TimeSigChange(0L, 4, 4)) },
            keySignatures = keySignatures.sortedBy { it.tick }.ifEmpty { listOf(KeySigChange(0L, 0, false)) },
            totalTicks = maxTick,
            durationMs = TempoMap.tickToMs(maxTick, tempoChanges, TARGET_TPQ),
            dynamics = dynamics.sortedBy { it.tick },
            pedalMarkings = pedalMarkings.sortedBy { it.tick },
            hairpins = hairpins.sortedBy { it.startTick },
            measureBoundaries = measureBoundaries,
            repeatInfos = repeatInfos,
        )
    }

    private fun toTargetTicks(rawDuration: Long, divisions: Int): Long =
        ((rawDuration * TARGET_TPQ) / divisions.coerceAtLeast(1)).coerceAtLeast(0L)

    private fun computeMidiPitch(pitchEl: Element): Int? {
        val step = textOfFirst(pitchEl, "step")?.uppercase() ?: return null
        val octave = textOfFirst(pitchEl, "octave")?.toIntOrNull() ?: return null
        val alter = textOfFirst(pitchEl, "alter")?.toDoubleOrNull()?.toInt() ?: 0
        val semitone = when (step) {
            "C" -> 0
            "D" -> 2
            "E" -> 4
            "F" -> 5
            "G" -> 7
            "A" -> 9
            "B" -> 11
            else -> return null
        }
        return ((octave + 1) * 12 + semitone + alter).coerceIn(0, 127)
    }

    private fun extractFingering(noteEl: Element): Int? {
        for (notationsEl in childElements(noteEl, "notations")) {
            for (techEl in childElements(notationsEl, "technical")) {
                val text = textOfFirst(techEl, "fingering")?.trim()
                val digit = text?.firstOrNull { it in '1'..'5' }?.digitToIntOrNull()
                if (digit != null) return digit
            }
        }
        return null
    }

    private fun extractSlurFlags(noteEl: Element): Pair<Boolean, Boolean> {
        var start = false
        var stop = false
        for (notationsEl in childElements(noteEl, "notations")) {
            for (slurEl in childElements(notationsEl, "slur")) {
                when (slurEl.getAttribute("type")) {
                    "start" -> start = true
                    "stop" -> stop = true
                }
            }
        }
        return start to stop
    }

    private fun extractArticulations(noteEl: Element): Triple<Boolean, Boolean, Boolean> {
        var staccato = false
        var accent = false
        var fermata = false
        for (notationsEl in childElements(noteEl, "notations")) {
            if (childElements(notationsEl, "fermata").isNotEmpty()) {
                fermata = true
            }
            for (artEl in childElements(notationsEl, "articulations")) {
                if (childElements(artEl, "staccato").isNotEmpty() || childElements(artEl, "staccatissimo").isNotEmpty()) {
                    staccato = true
                }
                if (childElements(artEl, "accent").isNotEmpty() || childElements(artEl, "strong-accent").isNotEmpty()) {
                    accent = true
                }
            }
        }
        return Triple(staccato, accent, fermata)
    }

    private fun extractOrnaments(noteEl: Element): Pair<Boolean, Boolean> {
        var trill = false
        var mordent = false
        for (notationsEl in childElements(noteEl, "notations")) {
            for (ornEl in childElements(notationsEl, "ornaments")) {
                if (childElements(ornEl, "trill-mark").isNotEmpty()) trill = true
                if (childElements(ornEl, "mordent").isNotEmpty() || childElements(ornEl, "inverted-mordent").isNotEmpty()) {
                    mordent = true
                }
            }
        }
        return trill to mordent
    }

    private fun childElements(parent: Element, tagName: String? = null): List<Element> {
        val list = mutableListOf<Element>()
        val nodes = parent.childNodes
        for (i in 0 until nodes.length) {
            val node = nodes.item(i)
            if (node.nodeType == Node.ELEMENT_NODE && node is Element) {
                if (tagName == null || node.tagName == tagName) {
                    list.add(node)
                }
            }
        }
        return list
    }

    private fun textOfFirst(parent: Element, tagName: String): String? =
        childElements(parent, tagName).firstOrNull()?.textContent?.trim()

    private fun newDocBuilder() = DocumentBuilderFactory.newInstance().apply {
        isNamespaceAware = false
        // Harden against external entity expansion in untrusted downloaded scores.
        runCatching { setFeature("http://apache.org/xml/features/disallow-doctype-decl", false) }
        runCatching { setFeature("http://xml.org/sax/features/external-general-entities", false) }
        runCatching { setFeature("http://xml.org/sax/features/external-parameter-entities", false) }
    }.newDocumentBuilder()
}
