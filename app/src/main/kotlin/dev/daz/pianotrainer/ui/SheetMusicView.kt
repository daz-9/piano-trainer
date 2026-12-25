package dev.daz.pianotrainer.ui

import android.graphics.Paint
import android.graphics.Typeface
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import dev.daz.pianotrainer.score.NotationMapper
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
 * Stationary, page-based grand-staff sheet-music renderer styled like real printed paper music.
 *
 * Measures stay completely still while playing; only the playhead highlight and note colors advance.
 * Pages turn cleanly when finishing the last step on the current page.
 */
@Composable
fun SheetMusicView(
    prepared: PreparedScore,
    steps: List<PracticeStep>,
    snapshot: PracticeSnapshot,
    modifier: Modifier = Modifier,
    isSelectingLoop: Boolean = false,
    pendingLoopRange: IntRange? = null,
    activeLoopRange: IntRange? = null,
    onMeasureTapped: ((Int) -> Unit)? = null,
) {
    val labelPaint = remember {
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = android.graphics.Color.rgb(92, 98, 110)
            typeface = Typeface.create(Typeface.SERIF, Typeface.ITALIC)
        }
    }
    val pagePaint = remember {
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = android.graphics.Color.rgb(110, 116, 128)
            textAlign = Paint.Align.RIGHT
            typeface = Typeface.create(Typeface.SERIF, Typeface.NORMAL)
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

    // Stores exact screen hit boxes for every measure rendered on the current page.
    val measureHitBoxes = remember { mutableListOf<Pair<Int, Rect>>() }

    Canvas(
        modifier = modifier
            .fillMaxSize()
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
        if (w <= 0f || h <= 0f || steps.isEmpty()) return@Canvas

        // Group steps by measure so every measure stays intact on one stationary system.
        val measureNumbers = steps.map { it.measureNumber }.distinct()
        val measuresPerSystem = if (w >= 1400f) 4 else 3
        val systemsPerPage = if (h >= 520f) 2 else 1
        val measuresPerPage = measuresPerSystem * systemsPerPage

        val activeIdx = snapshot.stepIndex.coerceIn(0, steps.lastIndex)
        val activeMeasure = steps[activeIdx].measureNumber
        val activeMeasurePos = measureNumbers.indexOf(activeMeasure).coerceAtLeast(0)
        val currentPage = activeMeasurePos / measuresPerPage
        val totalPages = ((measureNumbers.size - 1) / measuresPerPage) + 1

        val pageMeasureStart = currentPage * measuresPerPage
        val pageMeasures = measureNumbers.subList(
            pageMeasureStart,
            (pageMeasureStart + measuresPerPage).coerceAtMost(measureNumbers.size),
        )
        val visibleSystems = pageMeasures.chunked(measuresPerSystem)
        val systemCount = visibleSystems.size.coerceAtLeast(1)

        // Vertical layout: evenly spaced grand-staff systems on the page.
        val topPadding = (h * 0.07f).coerceIn(24f, 44f)
        val bottomPadding = (h * 0.07f).coerceIn(24f, 42f)
        val availableH = (h - topPadding - bottomPadding).coerceAtLeast(180f)
        val systemSlotH = availableH / systemsPerPage
        val staffSpacing = (systemSlotH / 16.5f).coerceIn(10f, 22f)
        val halfStep = staffSpacing / 2f
        val staffHeight = staffSpacing * 4f
        val interStaffGap = staffSpacing * 4.2f
        val grandHeight = staffHeight * 2f + interStaffGap

        val leftMargin = (w * 0.03f).coerceIn(28f, 52f)
        val rightMargin = w - leftMargin
        val keySig = prepared.score.initialKeySignature
        val ts = prepared.score.initialTimeSignature
        val noteRx = staffSpacing * 0.60f
        val noteRy = staffSpacing * 0.43f
        val stemHeight = staffSpacing * 3.1f

        val stepsByMeasure = steps.groupBy { it.measureNumber }
        val stepPositionByTick = steps.withIndex().associate { (idx, s) -> s.startTick to idx }

        for (sysIdx in 0 until systemCount) {
            val sysMeasures = visibleSystems[sysIdx]
            val slotTop = topPadding + sysIdx * systemSlotH
            val trebleTopY = slotTop + (systemSlotH - grandHeight) / 2f
            val bassTopY = trebleTopY + staffHeight + interStaffGap

            fun yForDiatonic(diatonicIndex: Int, clef: StaffClef): Float {
                return if (clef == StaffClef.TREBLE) {
                    (trebleTopY + staffHeight) - (diatonicIndex - NotationMapper.TREBLE_BOTTOM_LINE) * halfStep
                } else {
                    (bassTopY + staffHeight) - (diatonicIndex - NotationMapper.BASS_BOTTOM_LINE) * halfStep
                }
            }

            // Left grand-staff brace bar & 5 lines for treble + bass
            drawLine(BarLineColor, Offset(leftMargin, trebleTopY), Offset(leftMargin, bassTopY + staffHeight), strokeWidth = 4.5f)
            drawLine(BarLineColor, Offset(rightMargin, trebleTopY), Offset(rightMargin, bassTopY + staffHeight), strokeWidth = 2.5f)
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

            // Time signature only on the very first system of the piece (standard engraving)
            if (currentPage == 0 && sysIdx == 0) {
                glyphPaint.textSize = staffSpacing * 2.15f
                for (topY in listOf(trebleTopY, bassTopY)) {
                    drawContext.canvas.nativeCanvas.drawText(ts.numerator.toString(), headerX + staffSpacing * 0.4f, topY + staffSpacing * 1.78f, glyphPaint)
                    drawContext.canvas.nativeCanvas.drawText(ts.denominator.toString(), headerX + staffSpacing * 0.4f, topY + staffSpacing * 3.78f, glyphPaint)
                }
                headerX += staffSpacing * 1.9f
            } else {
                headerX += staffSpacing * 0.5f
            }

            // Divide remaining width equally across the stationary measures in this system.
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

                // Draw loop selection highlight (pending amber while selecting, subtle green when active).
                val isPendingBar = isSelectingLoop && pendingLoopRange != null && mNum in pendingLoopRange
                val isActiveLoopBar = !isSelectingLoop && activeLoopRange != null && mNum in activeLoopRange
                if (isPendingBar) {
                    drawRect(
                        color = LoopPendingFill,
                        topLeft = mRect.topLeft,
                        size = mRect.size,
                    )
                    drawRect(
                        color = LoopPendingBorder,
                        topLeft = mRect.topLeft,
                        size = mRect.size,
                        style = Stroke(width = 3f),
                    )
                } else if (isActiveLoopBar) {
                    drawRect(
                        color = LoopActiveFill,
                        topLeft = mRect.topLeft,
                        size = mRect.size,
                    )
                    drawRect(
                        color = LoopActiveBorder.copy(alpha = 0.65f),
                        topLeft = mRect.topLeft,
                        size = mRect.size,
                        style = Stroke(width = 2f),
                    )
                }

                // Measure number at start of measure
                labelPaint.textSize = (staffSpacing * 1.05f).coerceIn(16f, 22f)
                drawContext.canvas.nativeCanvas.drawText(
                    mNum.toString(),
                    mStartX + 6f,
                    trebleTopY - staffSpacing * 0.55f,
                    labelPaint,
                )

                // Draw barline at end of measure
                drawLine(
                    color = BarLineColor,
                    start = Offset(mEndX, trebleTopY),
                    end = Offset(mEndX, bassTopY + staffHeight),
                    strokeWidth = if (mNum == measureNumbers.last()) 3.5f else 1.8f,
                )

                val measureSteps = stepsByMeasure[mNum].orEmpty()
                if (measureSteps.isEmpty()) {
                    // Draw whole-measure rests on both staves (hanging below line 4 = index 1 from top).
                    val restW = staffSpacing * 1.15f
                    val restH = staffSpacing * 0.46f
                    val midX = mStartX + measureWidth / 2f
                    drawRect(
                        color = InkColor,
                        topLeft = Offset(midX - restW / 2f, trebleTopY + staffSpacing),
                        size = Size(restW, restH),
                    )
                    drawRect(
                        color = InkColor,
                        topLeft = Offset(midX - restW / 2f, bassTopY + staffSpacing),
                        size = Size(restW, restH),
                    )
                    continue
                }

                // Whole-measure rest if one hand is completely silent for the whole measure.
                val hasTrebleInMeasure = measureSteps.any { s -> s.notes.any { it.clef == StaffClef.TREBLE } }
                val hasBassInMeasure = measureSteps.any { s -> s.notes.any { it.clef == StaffClef.BASS } }
                val restW = staffSpacing * 1.15f
                val restH = staffSpacing * 0.46f
                val midX = mStartX + measureWidth / 2f
                if (!hasTrebleInMeasure) {
                    drawRect(
                        color = InkColor.copy(alpha = 0.78f),
                        topLeft = Offset(midX - restW / 2f, trebleTopY + staffSpacing),
                        size = Size(restW, restH),
                    )
                }
                if (!hasBassInMeasure) {
                    drawRect(
                        color = InkColor.copy(alpha = 0.78f),
                        topLeft = Offset(midX - restW / 2f, bassTopY + staffSpacing),
                        size = Size(restW, restH),
                    )
                }

                val padX = staffSpacing * 1.4f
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
                        // Subtle stationary vertical highlight behind the active note/chord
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

                        // Accidental when differing from key signature
                        if (note.spelled.showAccidental && note.spelled.accidental != 0) {
                            accidentalPaint.textSize = staffSpacing * 1.7f
                            accidentalPaint.color = android.graphics.Color.argb(
                                (color.alpha * 255).toInt(),
                                (color.red * 255).toInt(),
                                (color.green * 255).toInt(),
                                (color.blue * 255).toInt(),
                            )
                            val sym = if (note.spelled.accidental > 0) "♯" else "♭"
                            drawContext.canvas.nativeCanvas.drawText(
                                sym,
                                x - noteRx * 2.0f,
                                y + staffSpacing * 0.5f,
                                accidentalPaint,
                            )
                        }

                        drawNotehead(center = Offset(x, y), rx = noteRx, ry = noteRy, color = color)

                        val midLine = if (note.clef == StaffClef.TREBLE) {
                            NotationMapper.TREBLE_BOTTOM_LINE + 4
                        } else {
                            NotationMapper.BASS_BOTTOM_LINE + 4
                        }
                        val stemUp = note.spelled.diatonicIndex < midLine
                        val stemX = if (stemUp) x + noteRx - 1.2f else x - noteRx + 1.2f
                        val stemEndY = if (stemUp) y - stemHeight else y + stemHeight
                        drawLine(color = color, start = Offset(stemX, y), end = Offset(stemX, stemEndY), strokeWidth = 2.3f)
                    }

                    // Draw engraved fingering numbers (1–5): treble above staff/notes, bass below.
                    val trebleFingerings = step.notes
                        .filter { it.clef == StaffClef.TREBLE && it.event.fingering != null }
                        .sortedByDescending { it.event.pitch }
                    val bassFingerings = step.notes
                        .filter { it.clef == StaffClef.BASS && it.event.fingering != null }
                        .sortedBy { it.event.pitch }

                    fingeringPaint.textSize = (staffSpacing * 1.15f).coerceIn(15f, 22f)
                    val fingeringColorInt = if (isActive) {
                        android.graphics.Color.rgb(29, 111, 224)
                    } else if (stepPos < activeIdx || snapshot.isComplete) {
                        android.graphics.Color.rgb(154, 162, 174)
                    } else {
                        android.graphics.Color.rgb(42, 46, 54)
                    }
                    fingeringPaint.color = fingeringColorInt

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

                    // Wrong pressed keys drawn in red right on the current stationary step column.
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
                            drawNotehead(center = Offset(x, wy), rx = noteRx, ry = noteRy, color = NoteWrong)
                        }
                    }
                }
            }
        }

        // Subtle printed page number in bottom-right corner
        if (totalPages > 1) {
            pagePaint.textSize = (staffSpacing * 1.05f).coerceIn(18f, 24f)
            drawContext.canvas.nativeCanvas.drawText(
                "Page ${currentPage + 1} / $totalPages",
                rightMargin,
                h - 14f,
                pagePaint,
            )
        }
    }
}

private fun DrawScope.drawNotehead(
    center: Offset,
    rx: Float,
    ry: Float,
    color: Color,
) {
    rotate(degrees = -18f, pivot = center) {
        drawOval(
            color = color,
            topLeft = Offset(center.x - rx, center.y - ry),
            size = Size(rx * 2f, ry * 2f),
        )
    }
}
