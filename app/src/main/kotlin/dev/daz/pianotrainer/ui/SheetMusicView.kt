package dev.daz.pianotrainer.ui

import android.graphics.Paint
import android.graphics.Typeface
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import dev.daz.pianotrainer.score.NotationMapper
import dev.daz.pianotrainer.score.NoteDurationClassifier
import dev.daz.pianotrainer.score.PracticeSnapshot
import dev.daz.pianotrainer.score.PracticeStep
import dev.daz.pianotrainer.score.PreparedScore
import dev.daz.pianotrainer.score.StaffClef

// Real printed sheet-music paper palette
private val PaperBg = Color(0xFFFAF8F3)
private val InkColor = Color(0xFF181A1F)
private val StaffLineColor = Color(0xFF2D3138)
private val BarLineColor = Color(0xFF181A1F)
private val NoteCompleted = Color(0xFF9AA2AE)
private val NoteExpected = Color(0xFF1D6FE0)
private val NoteCorrect = Color(0xFF1E9E5A)
private val NoteWrong = Color(0xFFD93838)
private val PlayheadBg = Color(0x181D6FE0)
private val LoopPendingFill = Color(0x2BE6A817)
private val LoopPendingBorder = Color(0xFFC98A00)
private val LoopActiveFill = Color(0x181E9E5A)
private val LoopActiveBorder = Color(0xFF1E9E5A)

/**
 * Vertically scrollable sheet-music view made of stationary 4-measure grand-staff systems.
 *
 * - Never shifts notes sideways while playing.
 * - Scroll freely up/down through the entire piece to read ahead or select multi-bar loops.
 * - Smoothly scrolls only when the active measure moves to a different system.
 * - Renders hollow whole/half notes, dotted notes, eighth/sixteenth flags, whole-measure rests,
 *   engraved fingering numbers (1–5), and live right/wrong feedback.
 */
@Composable
fun SheetMusicView(
    prepared: PreparedScore,
    steps: List<PracticeStep>,
    snapshot: PracticeSnapshot,
    modifier: Modifier = Modifier,
    measuresPerSystem: Int = 4,
    isSelectingLoop: Boolean = false,
    pendingLoopRange: IntRange? = null,
    activeLoopRange: IntRange? = null,
    onMeasureTapped: ((Int) -> Unit)? = null,
) {
    if (steps.isEmpty()) {
        Box(modifier = modifier.fillMaxSize().background(PaperBg))
        return
    }

    val measureNumbers = remember(steps) { steps.map { it.measureNumber }.distinct() }
    val systems = remember(measureNumbers, measuresPerSystem) {
        measureNumbers.chunked(measuresPerSystem.coerceAtLeast(1))
    }
    val stepsByMeasure = remember(steps) { steps.groupBy { it.measureNumber } }
    val stepPositionByTick = remember(steps) {
        steps.withIndex().associate { (idx, s) -> s.startTick to idx }
    }

    val activeIdx = snapshot.stepIndex.coerceIn(0, steps.lastIndex)
    val activeMeasure = steps[activeIdx].measureNumber
    val activeSystemIdx = remember(systems, activeMeasure) {
        systems.indexOfFirst { activeMeasure in it }.coerceAtLeast(0)
    }

    val listState = rememberLazyListState()

    // Only auto-scroll when crossing onto a new system (not on every note press),
    // and never fight the user while they are selecting a loop range.
    LaunchedEffect(activeSystemIdx, isSelectingLoop) {
        if (!isSelectingLoop && systems.isNotEmpty()) {
            val visibleIndices = listState.layoutInfo.visibleItemsInfo.map { it.index }
            if (activeSystemIdx !in visibleIndices) {
                listState.animateScrollToItem(activeSystemIdx)
            }
        }
    }

    val labelPaint = remember {
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = android.graphics.Color.rgb(92, 98, 110)
            typeface = Typeface.create(Typeface.SERIF, Typeface.ITALIC)
        }
    }
    val glyphPaint = remember {
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = android.graphics.Color.rgb(24, 26, 31)
            textAlign = Paint.Align.CENTER
        }
    }
    val accidentalPaint = remember {
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            textAlign = Paint.Align.CENTER
        }
    }
    val fingeringPaint = remember {
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            textAlign = Paint.Align.CENTER
            typeface = Typeface.create(Typeface.SERIF, Typeface.BOLD)
        }
    }

    LazyColumn(
        state = listState,
        modifier = modifier
            .fillMaxSize()
            .background(PaperBg),
        contentPadding = PaddingValues(vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        itemsIndexed(
            items = systems,
            key = { sysIdx, sysMeasures -> "${sysIdx}_${sysMeasures.firstOrNull() ?: 0}" },
        ) { sysIdx, sysMeasures ->
            GrandStaffSystemRow(
                prepared = prepared,
                sysIdx = sysIdx,
                sysMeasures = sysMeasures,
                lastMeasureNumber = measureNumbers.last(),
                measuresPerSystem = measuresPerSystem,
                stepsByMeasure = stepsByMeasure,
                stepPositionByTick = stepPositionByTick,
                activeIdx = activeIdx,
                snapshot = snapshot,
                isSelectingLoop = isSelectingLoop,
                pendingLoopRange = pendingLoopRange,
                activeLoopRange = activeLoopRange,
                onMeasureTapped = onMeasureTapped,
                labelPaint = labelPaint,
                glyphPaint = glyphPaint,
                accidentalPaint = accidentalPaint,
                fingeringPaint = fingeringPaint,
            )
        }
    }
}

@Composable
private fun GrandStaffSystemRow(
    prepared: PreparedScore,
    sysIdx: Int,
    sysMeasures: List<Int>,
    lastMeasureNumber: Int,
    measuresPerSystem: Int,
    stepsByMeasure: Map<Int, List<PracticeStep>>,
    stepPositionByTick: Map<Long, Int>,
    activeIdx: Int,
    snapshot: PracticeSnapshot,
    isSelectingLoop: Boolean,
    pendingLoopRange: IntRange?,
    activeLoopRange: IntRange?,
    onMeasureTapped: ((Int) -> Unit)?,
    labelPaint: Paint,
    glyphPaint: Paint,
    accidentalPaint: Paint,
    fingeringPaint: Paint,
) {
    val measureHitBoxes = remember { mutableListOf<Pair<Int, Rect>>() }

    Canvas(
        modifier = Modifier
            .fillMaxWidth()
            .height(210.dp)
            .background(PaperBg)
            .pointerInput(isSelectingLoop, onMeasureTapped) {
                if (isSelectingLoop && onMeasureTapped != null) {
                    detectTapGestures { offset ->
                        val hit = measureHitBoxes.firstOrNull { (_, rect) -> rect.contains(offset) }
                        if (hit != null) onMeasureTapped(hit.first)
                    }
                }
            },
    ) {
        val w = size.width
        val h = size.height
        measureHitBoxes.clear()
        if (w <= 0f || h <= 0f) return@Canvas

        val staffSpacing = (h / 17.5f).coerceIn(11f, 22f)
        val halfStep = staffSpacing / 2f
        val staffHeight = staffSpacing * 4f
        val interStaffGap = staffSpacing * 4.2f
        val grandHeight = staffHeight * 2f + interStaffGap
        val trebleTopY = (h - grandHeight) / 2f
        val bassTopY = trebleTopY + staffHeight + interStaffGap

        val leftMargin = (w * 0.03f).coerceIn(28f, 52f)
        val rightMargin = w - leftMargin
        val keySig = prepared.score.initialKeySignature
        val ts = prepared.score.initialTimeSignature
        val tpq = prepared.score.ticksPerQuarter
        val noteRx = staffSpacing * 0.60f
        val noteRy = staffSpacing * 0.43f
        val stemHeight = staffSpacing * 3.1f

        fun yForDiatonic(diatonicIndex: Int, clef: StaffClef): Float {
            return if (clef == StaffClef.TREBLE) {
                (trebleTopY + staffHeight) - (diatonicIndex - NotationMapper.TREBLE_BOTTOM_LINE) * halfStep
            } else {
                (bassTopY + staffHeight) - (diatonicIndex - NotationMapper.BASS_BOTTOM_LINE) * halfStep
            }
        }

        // Left brace bar, right ending bar, and 5 lines for treble & bass staves.
        drawLine(BarLineColor, Offset(leftMargin, trebleTopY), Offset(leftMargin, bassTopY + staffHeight), strokeWidth = 4.5f)
        drawLine(BarLineColor, Offset(rightMargin, trebleTopY), Offset(rightMargin, bassTopY + staffHeight), strokeWidth = 2.4f)
        for (line in 0..4) {
            val ty = trebleTopY + line * staffSpacing
            val by = bassTopY + line * staffSpacing
            drawLine(StaffLineColor, Offset(leftMargin, ty), Offset(rightMargin, ty), strokeWidth = 1.5f)
            drawLine(StaffLineColor, Offset(leftMargin, by), Offset(rightMargin, by), strokeWidth = 1.5f)
        }

        // Clefs
        glyphPaint.textSize = staffSpacing * 4.7f
        drawContext.canvas.nativeCanvas.drawText(
            "\uD834\uDD1E", // 𝄞
            leftMargin + staffSpacing * 1.5f,
            trebleTopY + staffHeight * 0.96f,
            glyphPaint,
        )
        glyphPaint.textSize = staffSpacing * 3.7f
        drawContext.canvas.nativeCanvas.drawText(
            "\uD834\uDD22", // 𝄢
            leftMargin + staffSpacing * 1.5f,
            bassTopY + staffHeight * 0.78f,
            glyphPaint,
        )

        // Key signature
        var headerX = leftMargin + staffSpacing * 3.2f
        val keySymbol = if (keySig.sharpsFlats > 0) "♯" else "♭"
        glyphPaint.textSize = staffSpacing * 1.85f
        val trebleKeyPos = NotationMapper.keySignaturePositions(keySig.sharpsFlats, StaffClef.TREBLE)
        val bassKeyPos = NotationMapper.keySignaturePositions(keySig.sharpsFlats, StaffClef.BASS)
        for (k in trebleKeyPos.indices) {
            val x = headerX + k * (staffSpacing * 0.75f)
            drawContext.canvas.nativeCanvas.drawText(keySymbol, x, yForDiatonic(trebleKeyPos[k], StaffClef.TREBLE) + staffSpacing * 0.52f, glyphPaint)
            drawContext.canvas.nativeCanvas.drawText(keySymbol, x, yForDiatonic(bassKeyPos[k], StaffClef.BASS) + staffSpacing * 0.52f, glyphPaint)
        }
        headerX += trebleKeyPos.size * (staffSpacing * 0.75f) + staffSpacing * 0.6f

        // Time signature on first system only
        if (sysIdx == 0) {
            glyphPaint.textSize = staffSpacing * 2.15f
            for (topY in listOf(trebleTopY, bassTopY)) {
                drawContext.canvas.nativeCanvas.drawText(ts.numerator.toString(), headerX + staffSpacing * 0.4f, topY + staffSpacing * 1.78f, glyphPaint)
                drawContext.canvas.nativeCanvas.drawText(ts.denominator.toString(), headerX + staffSpacing * 0.4f, topY + staffSpacing * 3.78f, glyphPaint)
            }
            headerX += staffSpacing * 1.9f
        } else {
            headerX += staffSpacing * 0.5f
        }

        val contentWidth = (rightMargin - headerX).coerceAtLeast(100f)
        val measureWidth = contentWidth / measuresPerSystem.toFloat()

        for (mCol in sysMeasures.indices) {
            val mNum = sysMeasures[mCol]
            val mStartX = headerX + mCol * measureWidth
            val mEndX = mStartX + measureWidth

            val mRect = Rect(
                left = mStartX,
                top = trebleTopY - staffSpacing * 1.15f,
                right = mEndX,
                bottom = bassTopY + staffHeight + staffSpacing * 1.15f,
            )
            measureHitBoxes.add(mNum to mRect)

            // Loop highlights
            val isPendingBar = isSelectingLoop && pendingLoopRange != null && mNum in pendingLoopRange
            val isActiveLoopBar = !isSelectingLoop && activeLoopRange != null && mNum in activeLoopRange
            if (isPendingBar) {
                drawRect(color = LoopPendingFill, topLeft = mRect.topLeft, size = mRect.size)
                drawRect(color = LoopPendingBorder, topLeft = mRect.topLeft, size = mRect.size, style = Stroke(width = 3f))
            } else if (isActiveLoopBar) {
                drawRect(color = LoopActiveFill, topLeft = mRect.topLeft, size = mRect.size)
                drawRect(color = LoopActiveBorder.copy(alpha = 0.65f), topLeft = mRect.topLeft, size = mRect.size, style = Stroke(width = 2f))
            }

            // Measure number
            labelPaint.textSize = (staffSpacing * 1.05f).coerceIn(15f, 22f)
            drawContext.canvas.nativeCanvas.drawText(mNum.toString(), mStartX + 6f, trebleTopY - staffSpacing * 0.55f, labelPaint)

            // Barline at end of measure
            drawLine(
                color = BarLineColor,
                start = Offset(mEndX, trebleTopY),
                end = Offset(mEndX, bassTopY + staffHeight),
                strokeWidth = if (mNum == lastMeasureNumber) 3.8f else 1.8f,
            )

            val measureSteps = stepsByMeasure[mNum].orEmpty()
            val restW = staffSpacing * 1.15f
            val restH = staffSpacing * 0.46f
            val midX = mStartX + measureWidth / 2f

            if (measureSteps.isEmpty()) {
                drawRect(InkColor, Offset(midX - restW / 2f, trebleTopY + staffSpacing), Size(restW, restH))
                drawRect(InkColor, Offset(midX - restW / 2f, bassTopY + staffSpacing), Size(restW, restH))
                continue
            }

            if (measureSteps.none { s -> s.notes.any { it.clef == StaffClef.TREBLE } }) {
                drawRect(InkColor.copy(alpha = 0.78f), Offset(midX - restW / 2f, trebleTopY + staffSpacing), Size(restW, restH))
            }
            if (measureSteps.none { s -> s.notes.any { it.clef == StaffClef.BASS } }) {
                drawRect(InkColor.copy(alpha = 0.78f), Offset(midX - restW / 2f, bassTopY + staffSpacing), Size(restW, restH))
            }

            val padX = staffSpacing * 1.3f
            val innerW = (measureWidth - padX * 2f).coerceAtLeast(24f)

            for (localIdx in measureSteps.indices) {
                val step = measureSteps[localIdx]
                val x = if (measureSteps.size == 1) {
                    mStartX + measureWidth / 2f
                } else {
                    mStartX + padX + (innerW * localIdx) / measureSteps.size.toFloat() + (innerW / (measureSteps.size * 2f))
                }

                val stepPos = stepPositionByTick[step.startTick] ?: -1
                val isActive = stepPos == activeIdx && !snapshot.isComplete
                if (isActive) {
                    val cursorW = (innerW / measureSteps.size.coerceAtLeast(2)).coerceIn(staffSpacing * 1.8f, staffSpacing * 3.0f)
                    drawRect(
                        color = PlayheadBg,
                        topLeft = Offset(x - cursorW / 2f, trebleTopY - staffSpacing * 0.9f),
                        size = Size(cursorW, grandHeight + staffSpacing * 1.8f),
                    )
                }

                for (note in step.notes) {
                    val y = yForDiatonic(note.spelled.diatonicIndex, note.clef)
                    val color = when {
                        stepPos < activeIdx || snapshot.isComplete -> NoteCompleted
                        isActive && note.event.pitch in snapshot.matchedPitches -> NoteCorrect
                        isActive -> NoteExpected
                        else -> InkColor
                    }

                    val shape = NoteDurationClassifier.classify(note.event.durationTicks, tpq)

                    // Ledger lines
                    val ledgers = NotationMapper.ledgerLinePositions(note.spelled.diatonicIndex, note.clef)
                    for (lPos in ledgers) {
                        val ly = yForDiatonic(lPos, note.clef)
                        drawLine(
                            color = if (isActive) color else StaffLineColor,
                            start = Offset(x - noteRx * 1.55f, ly),
                            end = Offset(x + noteRx * 1.55f, ly),
                            strokeWidth = 1.9f,
                        )
                    }

                    // Accidental
                    if (note.spelled.showAccidental && note.spelled.accidental != 0) {
                        accidentalPaint.textSize = staffSpacing * 1.7f
                        accidentalPaint.color = android.graphics.Color.argb(
                            (color.alpha * 255).toInt(),
                            (color.red * 255).toInt(),
                            (color.green * 255).toInt(),
                            (color.blue * 255).toInt(),
                        )
                        val sym = if (note.spelled.accidental > 0) "♯" else "♭"
                        drawContext.canvas.nativeCanvas.drawText(sym, x - noteRx * 2.0f, y + staffSpacing * 0.5f, accidentalPaint)
                    }

                    // Notehead (hollow for whole/half, filled for quarter/eighth/sixteenth)
                    drawNotehead(
                        center = Offset(x, y),
                        rx = if (shape.isHollow) noteRx * 1.08f else noteRx,
                        ry = noteRy,
                        color = color,
                        hollow = shape.isHollow,
                        tilted = shape.hasStem,
                    )

                    // Augmentation dot (dotted half / dotted quarter)
                    if (shape.dotted) {
                        drawCircle(
                            color = color,
                            radius = (staffSpacing * 0.16f).coerceAtLeast(2.5f),
                            center = Offset(x + noteRx * 1.75f, y - staffSpacing * 0.15f),
                        )
                    }

                    // Stem + flags (for half, quarter, eighth, sixteenth)
                    if (shape.hasStem) {
                        val midLine = if (note.clef == StaffClef.TREBLE) {
                            NotationMapper.TREBLE_BOTTOM_LINE + 4
                        } else {
                            NotationMapper.BASS_BOTTOM_LINE + 4
                        }
                        val stemUp = note.spelled.diatonicIndex < midLine
                        val stemX = if (stemUp) x + noteRx - 1.2f else x - noteRx + 1.2f
                        val stemEndY = if (stemUp) y - stemHeight else y + stemHeight
                        drawLine(color = color, start = Offset(stemX, y), end = Offset(stemX, stemEndY), strokeWidth = 2.3f)

                        for (f in 0 until shape.flagCount) {
                            drawFlag(
                                stemX = stemX,
                                startY = if (stemUp) stemEndY + f * staffSpacing * 0.72f else stemEndY - f * staffSpacing * 0.72f,
                                stemUp = stemUp,
                                spacing = staffSpacing,
                                color = color,
                            )
                        }
                    }
                }

                // Fingering numbers (1–5)
                val trebleFingerings = step.notes
                    .filter { it.clef == StaffClef.TREBLE && it.event.fingering != null }
                    .sortedByDescending { it.event.pitch }
                val bassFingerings = step.notes
                    .filter { it.clef == StaffClef.BASS && it.event.fingering != null }
                    .sortedBy { it.event.pitch }

                fingeringPaint.textSize = (staffSpacing * 1.15f).coerceIn(14f, 21f)
                fingeringPaint.color = when {
                    isActive -> android.graphics.Color.rgb(29, 111, 224)
                    stepPos < activeIdx || snapshot.isComplete -> android.graphics.Color.rgb(154, 162, 174)
                    else -> android.graphics.Color.rgb(42, 46, 54)
                }

                val trebleTopNoteY = trebleFingerings.firstOrNull()
                    ?.let { yForDiatonic(it.spelled.diatonicIndex, StaffClef.TREBLE) }
                    ?: trebleTopY
                val trebleBaseY = minOf(trebleTopY - staffSpacing * 0.65f, trebleTopNoteY - staffSpacing * 1.1f)
                trebleFingerings.forEachIndexed { fIdx, fn ->
                    drawContext.canvas.nativeCanvas.drawText(
                        fn.event.fingering.toString(),
                        x,
                        trebleBaseY - fIdx * (staffSpacing * 1.1f),
                        fingeringPaint,
                    )
                }

                val bassBottomNoteY = bassFingerings.firstOrNull()
                    ?.let { yForDiatonic(it.spelled.diatonicIndex, StaffClef.BASS) }
                    ?: (bassTopY + staffHeight)
                val bassBaseY = maxOf(bassTopY + staffHeight + staffSpacing * 1.45f, bassBottomNoteY + staffSpacing * 1.85f)
                bassFingerings.forEachIndexed { fIdx, fn ->
                    drawContext.canvas.nativeCanvas.drawText(
                        fn.event.fingering.toString(),
                        x,
                        bassBaseY + fIdx * (staffSpacing * 1.1f),
                        fingeringPaint,
                    )
                }

                // Draw subtle inline rest mark if one hand is silent on this step
                // (and not still sustaining an earlier note across this tick).
                val hasTrebleNow = step.notes.any { it.clef == StaffClef.TREBLE }
                val hasBassNow = step.notes.any { it.clef == StaffClef.BASS }
                if (!hasTrebleNow || !hasBassNow) {
                    val sustainingTreble = hasTrebleNow || measureSteps.take(localIdx).any { prev ->
                        prev.notes.any { it.clef == StaffClef.TREBLE && it.event.endTick > step.startTick }
                    }
                    val sustainingBass = hasBassNow || measureSteps.take(localIdx).any { prev ->
                        prev.notes.any { it.clef == StaffClef.BASS && it.event.endTick > step.startTick }
                    }
                    val smallRestW = staffSpacing * 0.72f
                    val smallRestH = staffSpacing * 0.34f
                    val restColor = if (isActive) NoteExpected.copy(alpha = 0.55f) else InkColor.copy(alpha = 0.45f)
                    if (!sustainingTreble && measureSteps.any { s -> s.notes.any { it.clef == StaffClef.TREBLE } }) {
                        // Half-rest style marker sitting on middle line (line 3 = trebleTopY + 2 * staffSpacing)
                        drawRect(
                            color = restColor,
                            topLeft = Offset(x - smallRestW / 2f, trebleTopY + staffSpacing * 2f - smallRestH),
                            size = Size(smallRestW, smallRestH),
                        )
                    }
                    if (!sustainingBass && measureSteps.any { s -> s.notes.any { it.clef == StaffClef.BASS } }) {
                        drawRect(
                            color = restColor,
                            topLeft = Offset(x - smallRestW / 2f, bassTopY + staffSpacing * 2f - smallRestH),
                            size = Size(smallRestW, smallRestH),
                        )
                    }
                }

                // Wrong pressed keys as red ghost noteheads on the current step column
                if (isActive && snapshot.wrongPitches.isNotEmpty()) {
                    for (wrongPitch in snapshot.wrongPitches) {
                        val wrongClef = if (wrongPitch < 60) StaffClef.BASS else StaffClef.TREBLE
                        val spelled = NotationMapper.spellPitch(wrongPitch, keySig.sharpsFlats)
                        val wy = yForDiatonic(spelled.diatonicIndex, wrongClef)
                        val ledgers = NotationMapper.ledgerLinePositions(spelled.diatonicIndex, wrongClef)
                        for (lPos in ledgers) {
                            val ly = yForDiatonic(lPos, wrongClef)
                            drawLine(
                                color = NoteWrong.copy(alpha = 0.85f),
                                start = Offset(x - noteRx * 1.55f, ly),
                                end = Offset(x + noteRx * 1.55f, ly),
                                strokeWidth = 1.9f,
                            )
                        }
                        drawNotehead(center = Offset(x, wy), rx = noteRx, ry = noteRy, color = NoteWrong, hollow = false, tilted = true)
                    }
                }
            }
        }
    }
}

private fun DrawScope.drawNotehead(
    center: Offset,
    rx: Float,
    ry: Float,
    color: Color,
    hollow: Boolean,
    tilted: Boolean,
) {
    val angle = if (tilted) -18f else 0f
    rotate(degrees = angle, pivot = center) {
        if (hollow) {
            drawOval(
                color = PaperBg,
                topLeft = Offset(center.x - rx, center.y - ry),
                size = Size(rx * 2f, ry * 2f),
            )
            drawOval(
                color = color,
                topLeft = Offset(center.x - rx, center.y - ry),
                size = Size(rx * 2f, ry * 2f),
                style = Stroke(width = 2.8f),
            )
        } else {
            drawOval(
                color = color,
                topLeft = Offset(center.x - rx, center.y - ry),
                size = Size(rx * 2f, ry * 2f),
            )
        }
    }
}

private fun DrawScope.drawFlag(
    stemX: Float,
    startY: Float,
    stemUp: Boolean,
    spacing: Float,
    color: Color,
) {
    val path = Path().apply {
        moveTo(stemX, startY)
        if (stemUp) {
            cubicTo(
                stemX + spacing * 0.9f, startY + spacing * 0.35f,
                stemX + spacing * 1.05f, startY + spacing * 1.15f,
                stemX + spacing * 0.55f, startY + spacing * 1.75f,
            )
        } else {
            cubicTo(
                stemX + spacing * 0.9f, startY - spacing * 0.35f,
                stemX + spacing * 1.05f, startY - spacing * 1.15f,
                stemX + spacing * 0.55f, startY - spacing * 1.75f,
            )
        }
    }
    drawPath(path = path, color = color, style = Stroke(width = 2.8f))
}
