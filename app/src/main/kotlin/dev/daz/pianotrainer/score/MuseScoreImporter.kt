package dev.daz.pianotrainer.score

import org.w3c.dom.Element
import org.w3c.dom.Node
import java.io.ByteArrayInputStream
import java.util.zip.ZipInputStream
import javax.xml.parsers.DocumentBuilderFactory
import kotlin.math.roundToLong

/**
 * Pure-Kotlin MuseScore (.mscz compressed ZIP and .mscx XML, MuseScore 3 & 4) importer.
 * Extracts grand-staff notes (exact MIDI pitch), chords, multi-voice measures, pickup bars,
 * time/key signatures, tempo, dynamics, hairpin wedges, sustain pedals, slurs, ties, and fingerings.
 */
object MuseScoreImporter {
    private const val TARGET_TPQ = 480

    private data class RawNote(
        val pitch: Int,
        val startTick: Long,
        val durationTicks: Long,
        val staffNum: Int,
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
        isCompressedMscz: Boolean = looksLikeZip(bytes),
        fallbackTitle: String = "Untitled Score",
    ): Score {
        val xmlBytes = if (isCompressedMscz || looksLikeZip(bytes)) {
            extractMscxFromZip(bytes)
        } else {
            bytes
        }
        return parseMscx(xmlBytes, fallbackTitle)
    }

    fun looksLikeZip(bytes: ByteArray): Boolean =
        bytes.size >= 4 && bytes[0] == 0x50.toByte() && bytes[1] == 0x4B.toByte()

    fun zipContainsMscx(bytes: ByteArray): Boolean {
        if (!looksLikeZip(bytes)) return false
        return runCatching {
            ZipInputStream(ByteArrayInputStream(bytes)).use { zis ->
                var entry = zis.nextEntry
                while (entry != null) {
                    if (!entry.isDirectory && entry.name.endsWith(".mscx", ignoreCase = true)) {
                        return@use true
                    }
                    zis.closeEntry()
                    entry = zis.nextEntry
                }
                false
            }
        }.getOrDefault(false)
    }

    private fun extractMscxFromZip(bytes: ByteArray): ByteArray {
        ZipInputStream(ByteArrayInputStream(bytes)).use { zis ->
            var entry = zis.nextEntry
            while (entry != null) {
                if (!entry.isDirectory && entry.name.endsWith(".mscx", ignoreCase = true)) {
                    return zis.readBytes()
                }
                zis.closeEntry()
                entry = zis.nextEntry
            }
        }
        error("MSCZ archive does not contain a .mscx score file")
    }

    private fun parseMscx(xmlBytes: ByteArray, fallbackTitle: String): Score {
        val doc = newDocBuilder().parse(ByteArrayInputStream(xmlBytes))
        doc.documentElement.normalize()

        val scoreEl = childElements(doc.documentElement, "Score").firstOrNull()
            ?: doc.documentElement

        val metaTitle = childElements(scoreEl, "metaTag")
            .firstOrNull { it.getAttribute("name") == "workTitle" }
            ?.textContent?.trim()
            ?.takeIf { it.isNotEmpty() }

        val title = metaTitle ?: fallbackTitle

        val rawTempos = mutableListOf<Pair<Long, Int>>()
        val timeSignatures = mutableListOf<TimeSigChange>()
        val keySignatures = mutableListOf<KeySigChange>()
        val dynamics = mutableListOf<DynamicMarking>()
        val pedalMarkings = mutableListOf<PedalMarking>()
        val hairpins = mutableListOf<HairpinMarking>()
        val measureBoundaries = mutableListOf<MeasureBoundary>()
        val repeatInfos = mutableListOf<MeasureRepeatInfo>()
        val notesByStaff = LinkedHashMap<Int, MutableList<RawNote>>()
        var maxTick = 0L

        // Top-level <Staff id="1">, <Staff id="2">, ... directly under <Score> hold the measures.
        val staves = childElements(scoreEl, "Staff")
        staves.forEachIndexed { staffIdx, staffEl ->
            val staffNum = staffEl.getAttribute("id").toIntOrNull() ?: (staffIdx + 1)
            val isPrimaryStaff = staffIdx == 0
            var currentTimeSig = TimeSigChange(0L, 4, 4)
            var measureStartTick = 0L
            var openHairpin: Pair<Long, Boolean>? = null // (startTick, isCrescendo)
            var openSlur = false
            var activeVoltaLabel: String? = null

            val measures = childElements(staffEl, "Measure")
            measures.forEachIndexed { mIdx, measureEl ->
                val lenAttr = measureEl.getAttribute("len").takeIf { it.isNotBlank() }
                var measureMaxEnd = measureStartTick
                val mRepeatStart = isPrimaryStaff && childElements(measureEl, "startRepeat").isNotEmpty()
                val mRepeatEnd = isPrimaryStaff && childElements(measureEl, "endRepeat").isNotEmpty()
                var mVoltaStart = false
                var mVoltaEnd = false
                var mVoltaLabel: String? = activeVoltaLabel
                val voices = childElements(measureEl, "voice")

                // First pass over voice 0 to catch TimeSig at measure start before computing default length.
                voices.firstOrNull()?.let { v0 ->
                    childElements(v0, "TimeSig").firstOrNull()?.let { tsEl ->
                        val num = textOfFirst(tsEl, "sigN")?.toIntOrNull() ?: currentTimeSig.numerator
                        val den = textOfFirst(tsEl, "sigD")?.toIntOrNull() ?: currentTimeSig.denominator
                        currentTimeSig = TimeSigChange(measureStartTick, num, den)
                        if (isPrimaryStaff) {
                            timeSignatures.add(currentTimeSig)
                        }
                    }
                }

                val explicitMeasureLen = parseFractionTicks(lenAttr)
                val nominalMeasureLen = ((TARGET_TPQ.toLong() * 4L * currentTimeSig.numerator.toLong()) /
                    currentTimeSig.denominator.coerceAtLeast(1).toLong()).coerceAtLeast(1L)
                val expectedMeasureLen = explicitMeasureLen ?: nominalMeasureLen

                voices.forEachIndexed { voiceIdx, voiceEl ->
                    val voiceNum = voiceIdx + 1
                    var cursorTick = measureStartTick
                    var tupletNum = 1
                    var tupletDen = 1
                    var pendingSlurStart = false
                    var pendingFermata = false

                    for (child in childElements(voiceEl)) {
                        when (child.tagName) {
                            "KeySig" -> {
                                if (isPrimaryStaff) {
                                    val sf = textOfFirst(child, "concertKey")?.toIntOrNull()
                                        ?: textOfFirst(child, "accidental")?.toIntOrNull()
                                    if (sf != null) {
                                        keySignatures.add(KeySigChange(cursorTick, sf.coerceIn(-7, 7), isMinor = false))
                                    }
                                }
                            }

                            "Tempo" -> {
                                if (isPrimaryStaff) {
                                    // MuseScore stores <tempo> in quarter-notes per second (e.g. 2.0 = 120 BPM).
                                    val qps = textOfFirst(child, "tempo")?.toDoubleOrNull()
                                    if (qps != null && qps > 0.0) {
                                        val usPerQuarter = (1_000_000.0 / qps).toInt().coerceAtLeast(1)
                                        rawTempos.add(cursorTick to usPerQuarter)
                                    }
                                }
                            }

                            "Dynamic" -> {
                                if (isPrimaryStaff) {
                                    val sub = textOfFirst(child, "subtype")?.trim()
                                    if (!sub.isNullOrBlank()) {
                                        dynamics.add(DynamicMarking(tick = cursorTick, label = sub))
                                    }
                                }
                            }

                            "Spanner" -> {
                                val type = child.getAttribute("type")
                                val isEnd = childElements(child, "prev").isNotEmpty()
                                when (type) {
                                    "HairPin" -> if (isPrimaryStaff) {
                                        if (!isEnd) {
                                            val hpEl = childElements(child, "HairPin").firstOrNull()
                                            val subtype = textOfFirst(hpEl, "subtype")?.toIntOrNull() ?: 0
                                            openHairpin?.let { (st, cresc) ->
                                                if (cursorTick > st) hairpins.add(HairpinMarking(st, cursorTick, cresc))
                                            }
                                            openHairpin = cursorTick to (subtype == 0)
                                        } else {
                                            openHairpin?.let { (st, cresc) ->
                                                if (cursorTick > st) hairpins.add(HairpinMarking(st, cursorTick, cresc))
                                            }
                                            openHairpin = null
                                        }
                                    }

                                    "Pedal" -> {
                                        if (!isEnd) {
                                            pedalMarkings.add(PedalMarking(tick = cursorTick, isDown = true))
                                        } else {
                                            pedalMarkings.add(PedalMarking(tick = cursorTick, isDown = false))
                                        }
                                    }

                                    "Volta" -> if (isPrimaryStaff) {
                                        if (!isEnd) {
                                            val voltaEl = childElements(child, "Volta").firstOrNull()
                                            val endingsText = textOfFirst(voltaEl, "endings")?.trim()
                                            val customText = childElements(voltaEl, "Text")
                                                .firstOrNull()?.let { textOfFirst(it, "text") }?.trim()
                                            val label = customText?.takeIf { it.isNotEmpty() }
                                                ?: endingsText?.takeIf { it.isNotEmpty() }?.let { "$it." }
                                                ?: "1."
                                            activeVoltaLabel = label
                                            mVoltaLabel = label
                                            mVoltaStart = true
                                        } else {
                                            mVoltaEnd = true
                                            activeVoltaLabel = null
                                        }
                                    }

                                    "Slur" -> {
                                        if (!isEnd) {
                                            pendingSlurStart = true
                                            openSlur = true
                                        } else if (openSlur) {
                                            // Mark the most recently added note on this staff as slurEnd.
                                            val list = notesByStaff[staffNum]
                                            if (!list.isNullOrEmpty()) {
                                                val last = list.last()
                                                list[list.lastIndex] = last.copy(slurEnd = true)
                                            }
                                            openSlur = false
                                        }
                                    }
                                }
                            }

                            "Tuplet" -> {
                                tupletNum = textOfFirst(child, "normalNotes")?.toIntOrNull()?.coerceAtLeast(1) ?: 2
                                tupletDen = textOfFirst(child, "actualNotes")?.toIntOrNull()?.coerceAtLeast(1) ?: 3
                            }

                            "endTuplet" -> {
                                tupletNum = 1
                                tupletDen = 1
                            }

                            "location" -> {
                                val fracTicks = parseFractionTicks(textOfFirst(child, "fractions"))
                                if (fracTicks != null) {
                                    cursorTick = (cursorTick + fracTicks).coerceAtLeast(measureStartTick)
                                }
                            }

                            "Rest" -> {
                                val durType = textOfFirst(child, "durationType")
                                val durTicks = if (durType == "measure") {
                                    parseFractionTicks(textOfFirst(child, "duration")) ?: expectedMeasureLen
                                } else {
                                    val dots = textOfFirst(child, "dots")?.toIntOrNull() ?: 0
                                    applyTuplet(durationTypeToTicks(durType, dots), tupletNum, tupletDen)
                                }
                                cursorTick += durTicks
                            }

                            "Fermata" -> {
                                pendingFermata = true
                            }

                            "Chord" -> {
                                val isGrace = childElements(child).any {
                                    it.tagName.startsWith("appoggiatura") || it.tagName.startsWith("acciaccatura") || it.tagName.startsWith("grace")
                                }

                                val durType = textOfFirst(child, "durationType")
                                val dots = textOfFirst(child, "dots")?.toIntOrNull() ?: 0
                                val durTicks = applyTuplet(durationTypeToTicks(durType, dots), tupletNum, tupletDen)
                                    .coerceAtLeast(1L)

                                var chordStaccato = false
                                var chordAccent = false
                                var chordFermata = pendingFermata
                                var chordTrill = false
                                var chordMordent = false
                                pendingFermata = false
                                for (artEl in childElements(child, "Articulation")) {
                                    val sub = textOfFirst(artEl, "subtype")?.lowercase().orEmpty()
                                    if ("staccato" in sub) chordStaccato = true
                                    if ("accent" in sub || "marcato" in sub) chordAccent = true
                                    if ("fermata" in sub) chordFermata = true
                                    if ("trill" in sub) chordTrill = true
                                    if ("mordent" in sub || "prall" in sub) chordMordent = true
                                }
                                for (ornEl in childElements(child, "Ornament")) {
                                    val sub = textOfFirst(ornEl, "subtype")?.lowercase().orEmpty()
                                    if ("trill" in sub) chordTrill = true
                                    if ("mordent" in sub || "prall" in sub) chordMordent = true
                                }

                                val chordNotes = childElements(child, "Note")
                                var slurConsumed = false
                                for (noteEl in chordNotes) {
                                    val pitch = textOfFirst(noteEl, "pitch")?.toIntOrNull()?.coerceIn(0, 127) ?: continue
                                    val fingering = childElements(noteEl, "Fingering")
                                        .firstOrNull()
                                        ?.let { textOfFirst(it, "text") }
                                        ?.firstOrNull { it in '1'..'5' }
                                        ?.digitToIntOrNull()
                                    val tieSpanners = childElements(noteEl, "Spanner")
                                        .filter { it.getAttribute("type") == "Tie" }
                                    val tieStart = tieSpanners.any { childElements(it, "Tie").isNotEmpty() || childElements(it, "next").isNotEmpty() }
                                    val tieStop = tieSpanners.any { childElements(it, "prev").isNotEmpty() }
                                    val slurStartNow = pendingSlurStart && !slurConsumed
                                    if (slurStartNow) slurConsumed = true

                                    notesByStaff.getOrPut(staffNum) { mutableListOf() }.add(
                                        RawNote(
                                            pitch = pitch,
                                            startTick = cursorTick,
                                            durationTicks = if (isGrace) (TARGET_TPQ / 8L) else durTicks,
                                            staffNum = staffNum,
                                            fingering = fingering,
                                            tieStart = tieStart,
                                            tieStop = tieStop,
                                            slurStart = slurStartNow,
                                            slurEnd = false,
                                            staccato = chordStaccato,
                                            accent = chordAccent,
                                            fermata = chordFermata,
                                            voice = voiceNum,
                                            isGrace = isGrace,
                                            trill = chordTrill,
                                            mordent = chordMordent,
                                        ),
                                    )
                                }
                                if (slurConsumed) pendingSlurStart = false
                                if (!isGrace) cursorTick += durTicks
                            }
                        }
                        if (cursorTick > measureMaxEnd) measureMaxEnd = cursorTick
                    }
                }

                val actualMeasureLen = (measureMaxEnd - measureStartTick).takeIf { it > 0L } ?: expectedMeasureLen
                val measureEnd = measureStartTick + actualMeasureLen
                if (isPrimaryStaff) {
                    val isPickup = mIdx == 0 && explicitMeasureLen != null && explicitMeasureLen < nominalMeasureLen
                    val num = if (isPickup) 0 else if (measureBoundaries.firstOrNull()?.number == 0) mIdx else mIdx + 1
                    measureBoundaries.add(
                        MeasureBoundary(
                            number = num,
                            startTick = measureStartTick,
                            lengthTicks = actualMeasureLen,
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
                measureStartTick = measureEnd
                if (measureEnd > maxTick) maxTick = measureEnd
            }

            if (isPrimaryStaff) {
                openHairpin?.let { (st, cresc) ->
                    if (maxTick > st) hairpins.add(HairpinMarking(st, maxTick, cresc))
                }
            }
        }

        val tempoChanges = TempoMap.build(rawTempos, TARGET_TPQ)
        val scoreParts = notesByStaff.toSortedMap().entries.mapIndexed { idx, (staffNum, rawNotes) ->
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
            val name = when (staffNum) {
                1 -> "Right Hand (Staff 1)"
                2 -> "Left Hand (Staff 2)"
                else -> "Staff $staffNum"
            }
            ScorePart(
                trackIndex = idx,
                name = name,
                channels = setOf(idx),
                isPercussion = false,
                notes = events,
                defaultHand = hand,
            )
        }.filter { it.notes.isNotEmpty() }

        val cleanPedals = mutableListOf<PedalMarking>()
        for (p in pedalMarkings.sortedBy { it.tick }) {
            val prev = cleanPedals.lastOrNull()
            if (prev != null && prev.isDown == p.isDown) continue
            cleanPedals.add(p)
        }

        return Score(
            title = title,
            smfFormat = 1,
            ticksPerQuarter = TARGET_TPQ,
            parts = scoreParts,
            tempoChanges = tempoChanges,
            timeSignatures = timeSignatures.associateBy { it.tick }.values.sortedBy { it.tick }
                .ifEmpty { listOf(TimeSigChange(0L, 4, 4)) },
            keySignatures = keySignatures.associateBy { it.tick }.values.sortedBy { it.tick }
                .ifEmpty { listOf(KeySigChange(0L, 0, false)) },
            totalTicks = maxTick,
            durationMs = TempoMap.tickToMs(maxTick, tempoChanges, TARGET_TPQ),
            dynamics = dynamics.sortedBy { it.tick },
            pedalMarkings = cleanPedals,
            hairpins = hairpins.sortedBy { it.startTick },
            measureBoundaries = measureBoundaries,
            repeatInfos = repeatInfos,
        )
    }

    private fun durationTypeToTicks(type: String?, dots: Int): Long {
        val base = when (type?.lowercase()) {
            "long" -> TARGET_TPQ * 16L
            "breve" -> TARGET_TPQ * 8L
            "whole" -> TARGET_TPQ * 4L
            "half" -> TARGET_TPQ * 2L
            "quarter" -> TARGET_TPQ.toLong()
            "eighth" -> TARGET_TPQ / 2L
            "16th" -> TARGET_TPQ / 4L
            "32nd" -> TARGET_TPQ / 8L
            "64th" -> TARGET_TPQ / 16L
            else -> TARGET_TPQ.toLong()
        }
        var total = base
        var add = base
        repeat(dots.coerceIn(0, 3)) {
            add /= 2L
            total += add
        }
        return total.coerceAtLeast(1L)
    }

    private fun applyTuplet(ticks: Long, normalNotes: Int, actualNotes: Int): Long {
        if (normalNotes == actualNotes || actualNotes <= 0) return ticks
        return ((ticks.toDouble() * normalNotes.toDouble()) / actualNotes.toDouble()).roundToLong().coerceAtLeast(1L)
    }

    private fun parseFractionTicks(fraction: String?): Long? {
        if (fraction.isNullOrBlank()) return null
        val parts = fraction.trim().split('/')
        if (parts.size != 2) return null
        val num = parts[0].toLongOrNull() ?: return null
        val den = parts[1].toLongOrNull()?.takeIf { it > 0L } ?: return null
        return ((TARGET_TPQ.toLong() * 4L * num) / den)
    }

    private fun childElements(parent: Element?, tagName: String? = null): List<Element> {
        if (parent == null) return emptyList()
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

    private fun textOfFirst(parent: Element?, tagName: String): String? =
        childElements(parent, tagName).firstOrNull()?.textContent?.trim()

    private fun newDocBuilder() = DocumentBuilderFactory.newInstance().apply {
        isNamespaceAware = false
        runCatching { setFeature("http://apache.org/xml/features/disallow-doctype-decl", false) }
        runCatching { setFeature("http://xml.org/sax/features/external-general-entities", false) }
        runCatching { setFeature("http://xml.org/sax/features/external-parameter-entities", false) }
    }.newDocumentBuilder()
}
