package dev.daz.pianotrainer.ui

import android.graphics.Paint
import android.graphics.Typeface
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.nativeCanvas
import dev.daz.pianotrainer.score.NotationMapper
import dev.daz.pianotrainer.score.PracticeSnapshot
import dev.daz.pianotrainer.score.PracticeStep
import dev.daz.pianotrainer.score.PreparedScore
import dev.daz.pianotrainer.score.StaffClef

private val StaffBg = Color(0xFF13161C)
private val StaffLineColor = Color(0xFF3E4656)
private val BarLineColor = Color(0xFF566075)
private val NoteDefault = Color(0xFFE6E9EF)
private val NoteCompleted = Color(0xFF647084)
private val NoteExpected = Color(0xFF5BA4FC)
private val NoteCorrect = Color(0xFF5BD187)
private val NoteWrong = Color(0xFFE86C6C)
private val PlayheadBg = Color(0x1F5BA4FC)

/**
 * Dark-first, high-contrast grand-staff sheet-music renderer with live MIDI feedback.
 * Shows expected notes, matched/completed notes, and ghost noteheads for wrong pressed keys.
 */
@Composable
fun SheetMusicView(
    prepared: PreparedScore,
    steps: List<PracticeStep>,
    snapshot: PracticeSnapshot,
    modifier: Modifier = Modifier,
) {
    val labelPaint = remember {
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = android.graphics.Color.rgb(138, 148, 166)
            textSize = 26f
            typeface = Typeface.MONOSPACE
        }
    }
    val glyphPaint = remember {
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = android.graphics.Color.rgb(220, 226, 236)
            textAlign = Paint.Align.CENTER
        }
    }
    val accidentalPaint = remember {
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            textAlign = Paint.Align.CENTER
        }
    }

    Canvas(
        modifier = modifier
            .fillMaxSize()
            .background(StaffBg),
    ) {
        val w = size.width
        val h = size.height
        if (w <= 0f || h <= 0f) return@Canvas

        // Vertical layout geometry for grand staff (centered with generous margins).
        val staffSpacing = (h / 22f).coerceIn(14f, 28f) // distance between adjacent staff lines
        val halfStep = staffSpacing / 2f
        val staffHeight = staffSpacing * 4f
        val interStaffGap = staffSpacing * 4.4f
        val grandHeight = staffHeight * 2f + interStaffGap
        val trebleTopY = (h - grandHeight) / 2f
        val bassTopY = trebleTopY + staffHeight + interStaffGap
        val leftMargin = 40f

        fun yForDiatonic(diatonicIndex: Int, clef: StaffClef): Float {
            return if (clef == StaffClef.TREBLE) {
                val bottomY = trebleTopY + staffHeight
                bottomY - (diatonicIndex - NotationMapper.TREBLE_BOTTOM_LINE) * halfStep
            } else {
                val bottomY = bassTopY + staffHeight
                bottomY - (diatonicIndex - NotationMapper.BASS_BOTTOM_LINE) * halfStep
            }
        }

        // Draw brace bar & 5 lines for both staves.
        drawLine(
            color = BarLineColor,
            start = Offset(leftMargin, trebleTopY),
            end = Offset(leftMargin, bassTopY + staffHeight),
            strokeWidth = 5f,
        )
        for (i in 0..4) {
            val ty = trebleTopY + i * staffSpacing
            val by = bassTopY + i * staffSpacing
            drawLine(StaffLineColor, Offset(leftMargin, ty), Offset(w - 20f, ty), strokeWidth = 1.6f)
            drawLine(StaffLineColor, Offset(leftMargin, by), Offset(w - 20f, by), strokeWidth = 1.6f)
        }

        // Clef glyphs
        glyphPaint.textSize = staffSpacing * 4.6f
        drawContext.canvas.nativeCanvas.drawText(
            "\uD834\uDD1E", // Treble clef 𝄞
            leftMargin + staffSpacing * 1.6f,
            trebleTopY + staffHeight * 0.96f,
            glyphPaint,
        )
        glyphPaint.textSize = staffSpacing * 3.7f
        drawContext.canvas.nativeCanvas.drawText(
            "\uD834\uDD22", // Bass clef 𝄢
            leftMargin + staffSpacing * 1.6f,
            bassTopY + staffHeight * 0.78f,
            glyphPaint,
        )

        // Key signature
        val keySig = prepared.score.initialKeySignature
        var headerX = leftMargin + staffSpacing * 3.4f
        val keySymbol = if (keySig.sharpsFlats > 0) "♯" else "♭"
        glyphPaint.textSize = staffSpacing * 1.9f
        val trebleKeyPos = NotationMapper.keySignaturePositions(keySig.sharpsFlats, StaffClef.TREBLE)
        val bassKeyPos = NotationMapper.keySignaturePositions(keySig.sharpsFlats, StaffClef.BASS)
        for (i in trebleKeyPos.indices) {
            val x = headerX + i * (staffSpacing * 0.8f)
            drawContext.canvas.nativeCanvas.drawText(
                keySymbol,
                x,
                yForDiatonic(trebleKeyPos[i], StaffClef.TREBLE) + staffSpacing * 0.55f,
                glyphPaint,
            )
            drawContext.canvas.nativeCanvas.drawText(
                keySymbol,
                x,
                yForDiatonic(bassKeyPos[i], StaffClef.BASS) + staffSpacing * 0.55f,
                glyphPaint,
            )
        }
        headerX += trebleKeyPos.size * (staffSpacing * 0.8f) + staffSpacing * 0.9f

        // Time signature
        val ts = prepared.score.initialTimeSignature
        glyphPaint.textSize = staffSpacing * 2.15f
        for (topY in listOf(trebleTopY, bassTopY)) {
            drawContext.canvas.nativeCanvas.drawText(
                ts.numerator.toString(),
                headerX,
                topY + staffSpacing * 1.75f,
                glyphPaint,
            )
            drawContext.canvas.nativeCanvas.drawText(
                ts.denominator.toString(),
                headerX,
                topY + staffSpacing * 3.75f,
                glyphPaint,
            )
        }
        headerX += staffSpacing * 1.8f

        // Divider after header
        drawLine(
            color = BarLineColor,
            start = Offset(headerX, trebleTopY),
            end = Offset(headerX, bassTopY + staffHeight),
            strokeWidth = 2f,
        )

        if (steps.isEmpty()) return@Canvas

        // Sliding window anchored so current step stays ~22% past the header (easy read-ahead).
        val contentStart = headerX + staffSpacing * 1.6f
        val contentWidth = (w - contentStart - 30f).coerceAtLeast(100f)
        val stepSpacing = (staffSpacing * 3.1f).coerceIn(52f, 96f)
        val anchorX = contentStart + contentWidth * 0.16f
        val activeIdx = snapshot.stepIndex.coerceIn(0, steps.lastIndex)
        val noteRx = staffSpacing * 0.62f
        val noteRy = staffSpacing * 0.44f
        val stemHeight = staffSpacing * 3.1f

        // Highlight active step column
        drawRect(
            color = PlayheadBg,
            topLeft = Offset(anchorX - stepSpacing * 0.45f, trebleTopY - staffSpacing * 1.2f),
            size = Size(stepSpacing * 0.9f, grandHeight + staffSpacing * 2.4f),
        )

        var lastMeasure: Int? = null
        for (i in steps.indices) {
            val x = anchorX + (i - activeIdx) * stepSpacing
            val step = steps[i]
            if (x < headerX + 18f) {
                lastMeasure = step.measureNumber
                continue
            }
            if (x > w - 12f) break

            // Draw measure barline & measure number at measure boundaries
            if (lastMeasure != null && step.measureNumber != lastMeasure) {
                val bx = x - stepSpacing * 0.5f
                if (bx > headerX + 8f) {
                    drawLine(
                        color = BarLineColor,
                        start = Offset(bx, trebleTopY),
                        end = Offset(bx, bassTopY + staffHeight),
                        strokeWidth = 2f,
                    )
                    labelPaint.textSize = (staffSpacing * 1.0f).coerceIn(18f, 26f)
                    drawContext.canvas.nativeCanvas.drawText(
                        step.measureNumber.toString(),
                        bx + 6f,
                        trebleTopY - staffSpacing * 0.65f,
                        labelPaint,
                    )
                }
            } else if (lastMeasure == null) {
                labelPaint.textSize = (staffSpacing * 1.0f).coerceIn(18f, 26f)
                drawContext.canvas.nativeCanvas.drawText(
                    step.measureNumber.toString(),
                    x - 8f,
                    trebleTopY - staffSpacing * 0.65f,
                    labelPaint,
                )
            }
            lastMeasure = step.measureNumber

            // Draw notes inside this step
            for (note in step.notes) {
                val y = yForDiatonic(note.spelled.diatonicIndex, note.clef)
                val color = when {
                    i < activeIdx || snapshot.isComplete -> NoteCompleted
                    i == activeIdx && note.event.pitch in snapshot.matchedPitches -> NoteCorrect
                    i == activeIdx -> NoteExpected
                    else -> NoteDefault
                }

                // Ledger lines
                val ledgers = NotationMapper.ledgerLinePositions(note.spelled.diatonicIndex, note.clef)
                for (lPos in ledgers) {
                    val ly = yForDiatonic(lPos, note.clef)
                    drawLine(
                        color = if (i == activeIdx) color.copy(alpha = 0.8f) else StaffLineColor,
                        start = Offset(x - noteRx * 1.5f, ly),
                        end = Offset(x + noteRx * 1.5f, ly),
                        strokeWidth = 2f,
                    )
                }

                // Accidental if differing from key signature
                if (note.spelled.showAccidental && note.spelled.accidental != 0) {
                    accidentalPaint.textSize = staffSpacing * 1.75f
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

                // Notehead (tilted oval)
                drawNotehead(
                    center = Offset(x, y),
                    rx = noteRx,
                    ry = noteRy,
                    color = color,
                )

                // Stem (up if below middle line, down if on/above)
                val midLine = if (note.clef == StaffClef.TREBLE) {
                    NotationMapper.TREBLE_BOTTOM_LINE + 4
                } else {
                    NotationMapper.BASS_BOTTOM_LINE + 4
                }
                val stemUp = note.spelled.diatonicIndex < midLine
                val stemX = if (stemUp) x + noteRx - 1.5f else x - noteRx + 1.5f
                val stemEndY = if (stemUp) y - stemHeight else y + stemHeight
                drawLine(
                    color = color,
                    start = Offset(stemX, y),
                    end = Offset(stemX, stemEndY),
                    strokeWidth = 2.6f,
                )
            }
        }

        // Draw wrong pressed notes as red ghost noteheads on the playhead column so error is unmistakable.
        val keySf = prepared.score.initialKeySignature.sharpsFlats
        for (wrongPitch in snapshot.wrongPitches) {
            val wrongClef = if (wrongPitch < 60) StaffClef.BASS else StaffClef.TREBLE
            val spelled = NotationMapper.spellPitch(wrongPitch, keySf)
            val y = yForDiatonic(spelled.diatonicIndex, wrongClef)
            val ledgers = NotationMapper.ledgerLinePositions(spelled.diatonicIndex, wrongClef)
            for (lPos in ledgers) {
                val ly = yForDiatonic(lPos, wrongClef)
                drawLine(
                    color = NoteWrong.copy(alpha = 0.8f),
                    start = Offset(anchorX - noteRx * 1.5f, ly),
                    end = Offset(anchorX + noteRx * 1.5f, ly),
                    strokeWidth = 2f,
                )
            }
            drawNotehead(
                center = Offset(anchorX, y),
                rx = noteRx,
                ry = noteRy,
                color = NoteWrong,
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
