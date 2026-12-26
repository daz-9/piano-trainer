package dev.daz.pianotrainer.ui

import android.graphics.Paint
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.nativeCanvas
import dev.daz.pianotrainer.score.HairpinMarking
import dev.daz.pianotrainer.score.KeySigChange
import dev.daz.pianotrainer.score.MeasureRepeatInfo
import dev.daz.pianotrainer.score.NotationMapper
import dev.daz.pianotrainer.score.NoteVisualDuration
import dev.daz.pianotrainer.score.PedalMarking
import dev.daz.pianotrainer.score.PracticeStep
import dev.daz.pianotrainer.score.StaffClef
import dev.daz.pianotrainer.score.TimeSigChange

/**
 * Low-level Canvas drawing helpers for [SheetMusicView].
 * Pure rendering routines parameterized by computed layout coordinates and paints.
 */
internal fun DrawScope.drawSystemFrameAndClefs(
    leftMargin: Float,
    rightMargin: Float,
    trebleTopY: Float,
    bassTopY: Float,
    staffSpacing: Float,
    staffHeight: Float,
    palette: SheetMusicPalette,
    hasBravura: Boolean,
    musicPaint: Paint,
) {
    drawLine(palette.barLine, Offset(leftMargin, trebleTopY), Offset(leftMargin, bassTopY + staffHeight), strokeWidth = 4.5f)
    drawLine(palette.barLine, Offset(rightMargin, trebleTopY), Offset(rightMargin, bassTopY + staffHeight), strokeWidth = 2.4f)
    for (line in 0..4) {
        val ty = trebleTopY + line * staffSpacing
        val by = bassTopY + line * staffSpacing
        drawLine(palette.staffLine, Offset(leftMargin, ty), Offset(rightMargin, ty), strokeWidth = 1.5f)
        drawLine(palette.staffLine, Offset(leftMargin, by), Offset(rightMargin, by), strokeWidth = 1.5f)
    }

    musicPaint.color = palette.ink.toArgb()
    if (hasBravura) {
        musicPaint.textSize = staffSpacing * 4.0f
        drawContext.canvas.nativeCanvas.drawText(Smufl.TREBLE_CLEF, leftMargin + staffSpacing * 1.5f, trebleTopY + staffSpacing * 3.0f, musicPaint)
        drawContext.canvas.nativeCanvas.drawText(Smufl.BASS_CLEF, leftMargin + staffSpacing * 1.5f, bassTopY + staffSpacing * 1.0f, musicPaint)
    } else {
        musicPaint.textSize = staffSpacing * 4.6f
        drawContext.canvas.nativeCanvas.drawText("\uD834\uDD1E", leftMargin + staffSpacing * 1.5f, trebleTopY + staffHeight * 0.96f, musicPaint)
        musicPaint.textSize = staffSpacing * 3.7f
        drawContext.canvas.nativeCanvas.drawText("\uD834\uDD22", leftMargin + staffSpacing * 1.5f, bassTopY + staffHeight * 0.78f, musicPaint)
    }
}

internal fun DrawScope.drawSystemKeyAndTimeHeader(
    leftMargin: Float,
    trebleTopY: Float,
    bassTopY: Float,
    staffSpacing: Float,
    sysIdx: Int,
    sysKeySig: KeySigChange,
    sysTimeSig: TimeSigChange,
    hasBravura: Boolean,
    musicPaint: Paint,
    timeSigPaint: Paint,
    yForDiatonic: (Int, StaffClef) -> Float,
): Float {
    var headerX = leftMargin + staffSpacing * 3.1f
    val sharpGlyph = if (hasBravura) Smufl.SHARP else "♯"
    val flatGlyph = if (hasBravura) Smufl.FLAT else "♭"
    val keyGlyph = if (sysKeySig.sharpsFlats > 0) sharpGlyph else flatGlyph
    musicPaint.textSize = if (hasBravura) staffSpacing * 3.8f else staffSpacing * 1.85f
    val yOffset = if (hasBravura) 0f else staffSpacing * 0.52f
    val trebleKeyPos = NotationMapper.keySignaturePositions(sysKeySig.sharpsFlats, StaffClef.TREBLE)
    val bassKeyPos = NotationMapper.keySignaturePositions(sysKeySig.sharpsFlats, StaffClef.BASS)
    for (k in trebleKeyPos.indices) {
        val x = headerX + k * (staffSpacing * 0.78f)
        drawContext.canvas.nativeCanvas.drawText(keyGlyph, x, yForDiatonic(trebleKeyPos[k], StaffClef.TREBLE) + yOffset, musicPaint)
        drawContext.canvas.nativeCanvas.drawText(keyGlyph, x, yForDiatonic(bassKeyPos[k], StaffClef.BASS) + yOffset, musicPaint)
    }
    headerX += trebleKeyPos.size * (staffSpacing * 0.78f) + staffSpacing * 0.65f

    if (sysIdx == 0) {
        timeSigPaint.textSize = staffSpacing * 2.25f
        for (topY in listOf(trebleTopY, bassTopY)) {
            drawContext.canvas.nativeCanvas.drawText(sysTimeSig.numerator.toString(), headerX + staffSpacing * 0.45f, topY + staffSpacing * 1.82f, timeSigPaint)
            drawContext.canvas.nativeCanvas.drawText(sysTimeSig.denominator.toString(), headerX + staffSpacing * 0.45f, topY + staffSpacing * 3.82f, timeSigPaint)
        }
        headerX += staffSpacing * 1.95f
    } else {
        headerX += staffSpacing * 0.5f
    }
    return headerX
}

internal fun DrawScope.drawMeasureBarlinesAndVolta(
    mStartX: Float,
    mEndX: Float,
    mCol: Int,
    mNum: Int,
    lastMeasureNumber: Int,
    trebleTopY: Float,
    bassTopY: Float,
    staffSpacing: Float,
    staffHeight: Float,
    repInfo: MeasureRepeatInfo?,
    palette: SheetMusicPalette,
    labelPaint: Paint,
) {
    val dotR = (staffSpacing * 0.17f).coerceAtLeast(2.4f)

    if (repInfo?.repeatStart == true) {
        drawLine(palette.barLine, Offset(mStartX + 2.5f, trebleTopY), Offset(mStartX + 2.5f, bassTopY + staffHeight), strokeWidth = 5.0f)
        drawLine(palette.barLine, Offset(mStartX + 9.5f, trebleTopY), Offset(mStartX + 9.5f, bassTopY + staffHeight), strokeWidth = 1.8f)
        val dotX = mStartX + 15.5f
        for (topY in listOf(trebleTopY, bassTopY)) {
            drawCircle(palette.barLine, radius = dotR, center = Offset(dotX, topY + staffSpacing * 1.5f))
            drawCircle(palette.barLine, radius = dotR, center = Offset(dotX, topY + staffSpacing * 2.5f))
        }
    }

    if (repInfo?.repeatEnd == true) {
        val dotX = mEndX - 15.5f
        for (topY in listOf(trebleTopY, bassTopY)) {
            drawCircle(palette.barLine, radius = dotR, center = Offset(dotX, topY + staffSpacing * 1.5f))
            drawCircle(palette.barLine, radius = dotR, center = Offset(dotX, topY + staffSpacing * 2.5f))
        }
        drawLine(palette.barLine, Offset(mEndX - 9.5f, trebleTopY), Offset(mEndX - 9.5f, bassTopY + staffHeight), strokeWidth = 1.8f)
        drawLine(palette.barLine, Offset(mEndX - 2.5f, trebleTopY), Offset(mEndX - 2.5f, bassTopY + staffHeight), strokeWidth = 5.0f)
    } else {
        drawLine(
            color = palette.barLine,
            start = Offset(mEndX, trebleTopY),
            end = Offset(mEndX, bassTopY + staffHeight),
            strokeWidth = if (mNum == lastMeasureNumber) 3.8f else 1.8f,
        )
    }

    val voltaLabel = repInfo?.voltaLabel ?: return
    val voltaY = trebleTopY - staffSpacing * 2.15f
    val hookH = staffSpacing * 1.15f
    drawLine(palette.barLine, Offset(mStartX + 2f, voltaY), Offset(mEndX - 2f, voltaY), strokeWidth = 1.8f)
    if (repInfo.voltaStart || mCol == 0) {
        drawLine(palette.barLine, Offset(mStartX + 2f, voltaY), Offset(mStartX + 2f, voltaY + hookH), strokeWidth = 1.8f)
        labelPaint.textSize = (staffSpacing * 1.15f).coerceIn(14f, 20f)
        drawContext.canvas.nativeCanvas.drawText(voltaLabel, mStartX + 9f, voltaY + staffSpacing * 1.0f, labelPaint)
    }
    if (repInfo.voltaEnd && repInfo.repeatEnd) {
        drawLine(palette.barLine, Offset(mEndX - 2f, voltaY), Offset(mEndX - 2f, voltaY + hookH), strokeWidth = 1.8f)
    }
}

internal fun DrawScope.drawOctavaBrackets(
    trebleShift: Int,
    bassShift: Int,
    noteAreaStart: Float,
    mEndX: Float,
    trebleTopY: Float,
    bassTopY: Float,
    staffSpacing: Float,
    staffHeight: Float,
    palette: SheetMusicPalette,
    labelPaint: Paint,
) {
    if (trebleShift == -7) {
        val bracketY = trebleTopY - staffSpacing * 2.1f
        labelPaint.textSize = (staffSpacing * 1.15f).coerceIn(14f, 20f)
        drawContext.canvas.nativeCanvas.drawText("8va", noteAreaStart + staffSpacing * 0.2f, bracketY + staffSpacing * 0.35f, labelPaint)
        drawLine(
            color = palette.staffLine.copy(alpha = 0.78f),
            start = Offset(noteAreaStart + staffSpacing * 1.85f, bracketY),
            end = Offset(mEndX - staffSpacing * 0.5f, bracketY),
            strokeWidth = 1.6f,
            pathEffect = PathEffect.dashPathEffect(floatArrayOf(8f, 6f)),
        )
        drawLine(
            color = palette.staffLine.copy(alpha = 0.78f),
            start = Offset(mEndX - staffSpacing * 0.5f, bracketY),
            end = Offset(mEndX - staffSpacing * 0.5f, bracketY + staffSpacing * 0.7f),
            strokeWidth = 1.6f,
        )
    }
    if (bassShift == 7) {
        val bracketY = bassTopY + staffHeight + staffSpacing * 2.1f
        labelPaint.textSize = (staffSpacing * 1.15f).coerceIn(14f, 20f)
        drawContext.canvas.nativeCanvas.drawText("8vb", noteAreaStart + staffSpacing * 0.2f, bracketY + staffSpacing * 0.35f, labelPaint)
        drawLine(
            color = palette.staffLine.copy(alpha = 0.78f),
            start = Offset(noteAreaStart + staffSpacing * 1.85f, bracketY),
            end = Offset(mEndX - staffSpacing * 0.5f, bracketY),
            strokeWidth = 1.6f,
            pathEffect = PathEffect.dashPathEffect(floatArrayOf(8f, 6f)),
        )
        drawLine(
            color = palette.staffLine.copy(alpha = 0.78f),
            start = Offset(mEndX - staffSpacing * 0.5f, bracketY),
            end = Offset(mEndX - staffSpacing * 0.5f, bracketY - staffSpacing * 0.7f),
            strokeWidth = 1.6f,
        )
    }
}

internal fun DrawScope.drawGraceNotes(
    graceNotesHere: List<dev.daz.pianotrainer.score.StaffNote>,
    x: Float,
    trebleShift: Int,
    bassShift: Int,
    staffSpacing: Float,
    noteRx: Float,
    noteRy: Float,
    stemHeight: Float,
    palette: SheetMusicPalette,
    yForDiatonic: (Int, StaffClef) -> Float,
) {
    graceNotesHere.forEachIndexed { gIdx, gn ->
        val gShift = if (gn.clef == StaffClef.TREBLE) trebleShift else bassShift
        val gy = yForDiatonic(gn.spelled.diatonicIndex + gShift, gn.clef)
        val gx = x - staffSpacing * (1.85f + (graceNotesHere.lastIndex - gIdx) * 1.15f)
        val gRx = noteRx * 0.62f
        val gRy = noteRy * 0.62f
        val graceColor = palette.ink.copy(alpha = 0.85f)
        drawNotehead(Offset(gx, gy), gRx, gRy, graceColor, palette.background, hollow = false, tilted = true)
        val gStemX = gx + gRx - 0.8f
        val gStemTop = gy - stemHeight * 0.62f
        drawLine(graceColor, Offset(gStemX, gy), Offset(gStemX, gStemTop), strokeWidth = 1.6f)
        // Diagonal acciaccatura slash
        drawLine(
            graceColor,
            Offset(gStemX - gRx * 0.9f, gStemTop + staffSpacing * 0.95f),
            Offset(gStemX + gRx * 1.1f, gStemTop + staffSpacing * 0.25f),
            strokeWidth = 1.5f,
        )
    }
}

internal fun DrawScope.drawStepArticulationsAndOrnaments(
    step: PracticeStep,
    x: Float,
    trebleShift: Int,
    bassShift: Int,
    trebleTopY: Float,
    bassTopY: Float,
    staffSpacing: Float,
    stemUpByClef: Map<StaffClef, Boolean>,
    isActive: Boolean,
    isCompleted: Boolean,
    hasBravura: Boolean,
    palette: SheetMusicPalette,
    musicPaint: Paint,
    labelPaint: Paint,
    yForDiatonic: (Int, StaffClef) -> Float,
) {
    for (clef in listOf(StaffClef.TREBLE, StaffClef.BASS)) {
        val clefNotes = step.notes.filter { it.clef == clef }
        if (clefNotes.isEmpty()) continue
        val hasStacc = clefNotes.any { it.event.staccato }
        val hasAccent = clefNotes.any { it.event.accent }
        val hasFermata = clefNotes.any { it.event.fermata }
        val hasTrill = clefNotes.any { it.event.trill }
        val hasMordent = clefNotes.any { it.event.mordent }
        if (!hasStacc && !hasAccent && !hasFermata && !hasTrill && !hasMordent) continue

        val shift = if (clef == StaffClef.TREBLE) trebleShift else bassShift
        val ys = clefNotes.map { yForDiatonic(it.spelled.diatonicIndex + shift, clef) }
        val clefStemUp = stemUpByClef[clef] ?: true
        val artBelow = clefStemUp
        var artY = if (artBelow) ys.max() + staffSpacing * 0.95f else ys.min() - staffSpacing * 0.95f
        val artColor = when {
            isCompleted -> palette.noteCompleted
            isActive -> palette.noteExpected
            else -> palette.ink
        }

        if (hasStacc) {
            drawCircle(artColor, radius = (staffSpacing * 0.17f).coerceAtLeast(2.4f), center = Offset(x, artY))
            artY += if (artBelow) staffSpacing * 0.85f else -staffSpacing * 0.85f
        }
        if (hasAccent) {
            if (hasBravura) {
                musicPaint.textSize = staffSpacing * 3.5f
                musicPaint.color = artColor.toArgb()
                val glyph = if (artBelow) Smufl.ACCENT_BELOW else Smufl.ACCENT_ABOVE
                drawContext.canvas.nativeCanvas.drawText(glyph, x, artY, musicPaint)
                musicPaint.color = palette.ink.toArgb()
            } else {
                val aw = staffSpacing * 0.55f
                val ah = staffSpacing * 0.28f
                drawLine(artColor, Offset(x - aw, artY - ah), Offset(x + aw, artY), strokeWidth = 2.0f)
                drawLine(artColor, Offset(x - aw, artY + ah), Offset(x + aw, artY), strokeWidth = 2.0f)
            }
        }
        if (hasFermata) {
            val staffTop = if (clef == StaffClef.TREBLE) trebleTopY else bassTopY
            val fermataY = minOf(staffTop - staffSpacing * 0.9f, ys.min() - staffSpacing * 1.4f)
            if (hasBravura) {
                musicPaint.textSize = staffSpacing * 3.8f
                musicPaint.color = artColor.toArgb()
                drawContext.canvas.nativeCanvas.drawText(Smufl.FERMATA_ABOVE, x, fermataY, musicPaint)
                musicPaint.color = palette.ink.toArgb()
            } else {
                drawCircle(artColor, radius = 2.5f, center = Offset(x, fermataY))
            }
        }
        if (hasTrill || hasMordent) {
            val staffTop = if (clef == StaffClef.TREBLE) trebleTopY else bassTopY
            val ornY = minOf(staffTop - staffSpacing * 1.0f, ys.min() - staffSpacing * 1.6f)
            val glyph = if (hasTrill) Smufl.ORNAMENT_TRILL else Smufl.ORNAMENT_MORDENT
            if (hasBravura) {
                musicPaint.textSize = staffSpacing * 3.4f
                musicPaint.color = artColor.toArgb()
                drawContext.canvas.nativeCanvas.drawText(glyph, x, ornY, musicPaint)
                musicPaint.color = palette.ink.toArgb()
            } else {
                labelPaint.textSize = (staffSpacing * 1.15f).coerceIn(14f, 20f)
                drawContext.canvas.nativeCanvas.drawText(if (hasTrill) "tr" else "~", x, ornY, labelPaint)
            }
        }
    }
}

internal fun DrawScope.drawBeamGroups(
    beamAnchors: List<StemAnchor>,
    stemHeight: Float,
    staffSpacing: Float,
    activeIdx: Int,
    isComplete: Boolean,
    palette: SheetMusicPalette,
    labelPaint: Paint,
) {
    val beamGroups = beamAnchors.groupBy { it.clef to it.beatBucket }
    for ((_, group) in beamGroups) {
        val sorted = group.sortedBy { it.x }
        if (sorted.size == 1) {
            val a = sorted.first()
            val stemEndY = if (a.stemUp) a.noteY - stemHeight else a.noteY + stemHeight
            drawLine(a.color, Offset(a.stemX, a.noteY), Offset(a.stemX, stemEndY), strokeWidth = 2.3f)
            val flagCount = if (a.duration == NoteVisualDuration.SIXTEENTH) 2 else 1
            for (f in 0 until flagCount) {
                val fy = if (a.stemUp) stemEndY + f * staffSpacing * 0.72f else stemEndY - f * staffSpacing * 0.72f
                drawFlag(a.stemX, fy, a.stemUp, staffSpacing, a.color)
            }
        } else {
            val groupUp = sorted.count { it.stemUp } >= (sorted.size + 1) / 2
            val first = sorted.first()
            val last = sorted.last()
            val beamYStart = if (groupUp) sorted.minOf { it.noteY } - stemHeight else sorted.maxOf { it.noteY } + stemHeight
            val rawSlope = (last.noteY - first.noteY) / (last.x - first.x).coerceAtLeast(1f)
            val slope = rawSlope.coerceIn(-0.22f, 0.22f)
            val beamThickness = (staffSpacing * 0.34f).coerceIn(4f, 7f)
            val beamColor = when {
                sorted.any { it.stepIndex == activeIdx && !isComplete } -> palette.noteExpected
                sorted.all { it.stepIndex < activeIdx || isComplete } -> palette.noteCompleted
                else -> palette.ink
            }

            fun beamYAt(px: Float): Float = beamYStart + (px - first.x) * slope

            for (a in sorted) {
                drawLine(a.color, Offset(a.stemX, a.noteY), Offset(a.stemX, beamYAt(a.stemX)), strokeWidth = 2.3f)
            }
            drawLine(beamColor, Offset(first.stemX, beamYAt(first.stemX)), Offset(last.stemX, beamYAt(last.stemX)), strokeWidth = beamThickness)

            if (sorted.size == 3 && sorted.any { it.triplet }) {
                val midBeamX = (first.stemX + last.stemX) / 2f
                val midBeamY = beamYAt(midBeamX) + if (groupUp) -staffSpacing * 0.55f else staffSpacing * 1.15f
                labelPaint.textSize = (staffSpacing * 1.05f).coerceIn(13f, 18f)
                val oldAlign = labelPaint.textAlign
                labelPaint.textAlign = Paint.Align.CENTER
                drawContext.canvas.nativeCanvas.drawText("3", midBeamX, midBeamY, labelPaint)
                labelPaint.textAlign = oldAlign
            }

            val secOffset = if (groupUp) beamThickness * 1.65f else -beamThickness * 1.65f
            for (idx in 0 until sorted.lastIndex) {
                val a = sorted[idx]
                val b = sorted[idx + 1]
                if (a.duration == NoteVisualDuration.SIXTEENTH && b.duration == NoteVisualDuration.SIXTEENTH) {
                    drawLine(
                        beamColor,
                        Offset(a.stemX, beamYAt(a.stemX) + secOffset),
                        Offset(b.stemX, beamYAt(b.stemX) + secOffset),
                        strokeWidth = beamThickness * 0.85f,
                    )
                }
            }
        }
    }
}

internal fun DrawScope.drawTiesAndSlurs(
    systemCurves: List<CurveAnchor>,
    noteRx: Float,
    noteRy: Float,
    staffSpacing: Float,
    palette: SheetMusicPalette,
) {
    for (clef in listOf(StaffClef.TREBLE, StaffClef.BASS)) {
        val curves = systemCurves.filter { it.clef == clef }.sortedBy { it.x }
        var activeSlurStart: CurveAnchor? = null
        for (c in curves) {
            if (c.tieStart) {
                val dir = if (c.above) -1f else 1f
                val arc = Path().apply {
                    moveTo(c.x + noteRx * 0.9f, c.y + dir * noteRy * 0.9f)
                    quadraticTo(
                        c.x + staffSpacing * 1.4f,
                        c.y + dir * staffSpacing * 1.35f,
                        c.x + staffSpacing * 2.1f,
                        c.y + dir * noteRy * 0.9f,
                    )
                }
                drawPath(arc, color = palette.ink.copy(alpha = 0.72f), style = Stroke(width = 2.0f))
            }
            if (c.slurStart) {
                activeSlurStart = c
            }
            if (c.slurEnd && activeSlurStart != null && c.x > activeSlurStart.x) {
                val s = activeSlurStart
                val dir = if (s.above) -1f else 1f
                val midX = (s.x + c.x) / 2f
                val bow = (staffSpacing * 1.85f + (c.x - s.x) * 0.04f).coerceAtMost(staffSpacing * 3.2f)
                val midY = minOf(s.y, c.y) * (if (s.above) 1f else 0f) + maxOf(s.y, c.y) * (if (s.above) 0f else 1f) + dir * bow
                val arc = Path().apply {
                    moveTo(s.x, s.y + dir * staffSpacing * 0.65f)
                    quadraticTo(midX, midY, c.x, c.y + dir * staffSpacing * 0.65f)
                }
                drawPath(arc, color = palette.ink.copy(alpha = 0.75f), style = Stroke(width = 2.2f))
                activeSlurStart = null
            }
        }
    }
}

internal fun DrawScope.drawHairpins(
    hairpins: List<HairpinMarking>,
    sysStartTick: Long,
    sysEndTick: Long,
    headerX: Float,
    systemRightX: Float,
    dynamicsY: Float,
    staffSpacing: Float,
    palette: SheetMusicPalette,
    tickToSystemX: (Long) -> Float?,
) {
    val wedgeHalfH = staffSpacing * 0.46f
    val wedgeY = dynamicsY - staffSpacing * 0.25f
    for (hp in hairpins) {
        if (hp.endTick <= sysStartTick || hp.startTick >= sysEndTick) continue
        val sx = if (hp.startTick < sysStartTick) headerX else (tickToSystemX(hp.startTick) ?: continue)
        val ex = if (hp.endTick > sysEndTick) systemRightX else (tickToSystemX(hp.endTick) ?: continue)
        if (ex - sx < 10f) continue
        val ink = palette.ink.copy(alpha = 0.85f)
        if (hp.isCrescendo) {
            drawLine(ink, Offset(sx, wedgeY), Offset(ex, wedgeY - wedgeHalfH), strokeWidth = 2.0f)
            drawLine(ink, Offset(sx, wedgeY), Offset(ex, wedgeY + wedgeHalfH), strokeWidth = 2.0f)
        } else {
            drawLine(ink, Offset(sx, wedgeY - wedgeHalfH), Offset(ex, wedgeY), strokeWidth = 2.0f)
            drawLine(ink, Offset(sx, wedgeY + wedgeHalfH), Offset(ex, wedgeY), strokeWidth = 2.0f)
        }
    }
}

internal fun DrawScope.drawPedalMarkings(
    pedalMarkings: List<PedalMarking>,
    sysStartTick: Long,
    sysEndTick: Long,
    headerX: Float,
    rightMargin: Float,
    pedalY: Float,
    staffSpacing: Float,
    hasBravura: Boolean,
    palette: SheetMusicPalette,
    musicPaint: Paint,
    tickToSystemX: (Long) -> Float?,
) {
    if (pedalMarkings.isEmpty()) return
    val sysPedals = pedalMarkings
        .filter { it.tick >= sysStartTick && it.tick < sysEndTick }
        .mapNotNull { pm -> tickToSystemX(pm.tick)?.let { x -> pm to x } }
    if (sysPedals.isEmpty()) return

    val xs = FloatArray(sysPedals.size) { i -> sysPedals[i].second }
    // For instant re-pedal (* followed immediately by Ped.), pull * left before Ped.
    for (i in 0 until sysPedals.lastIndex) {
        val cur = sysPedals[i].first
        val next = sysPedals[i + 1].first
        val minSep = if (cur.isDown != next.isDown) staffSpacing * 2.55f else staffSpacing * 2.0f
        if (xs[i + 1] - xs[i] < minSep) {
            if (!cur.isDown && next.isDown) {
                xs[i] = (xs[i + 1] - minSep).coerceAtLeast(headerX + staffSpacing * 0.4f)
            } else {
                xs[i + 1] = (xs[i] + minSep).coerceAtMost(rightMargin - staffSpacing * 0.4f)
            }
        }
    }
    // Forward pass to guarantee no remaining horizontal overlap.
    for (i in 1 until xs.size) {
        val prevDown = sysPedals[i - 1].first.isDown
        val curDown = sysPedals[i].first.isDown
        val minSep = if (prevDown || curDown) staffSpacing * 2.35f else staffSpacing * 1.6f
        if (xs[i] - xs[i - 1] < minSep) {
            xs[i] = (xs[i - 1] + minSep).coerceAtMost(rightMargin - staffSpacing * 0.4f)
        }
    }

    val pedalDownGlyph = if (hasBravura) Smufl.PEDAL_DOWN else "Ped."
    val pedalUpGlyph = if (hasBravura) Smufl.PEDAL_UP else "*"
    musicPaint.color = palette.pedal.toArgb()
    musicPaint.textSize = if (hasBravura) staffSpacing * 3.1f else staffSpacing * 1.45f
    for (i in sysPedals.indices) {
        val glyph = if (sysPedals[i].first.isDown) pedalDownGlyph else pedalUpGlyph
        drawContext.canvas.nativeCanvas.drawText(glyph, xs[i], pedalY, musicPaint)
    }
    musicPaint.color = palette.ink.toArgb()
}

internal fun DrawScope.drawInlineRest(
    topY: Float,
    staffSpacing: Float,
    x: Float,
    hasBravura: Boolean,
    musicPaint: Paint,
    color: Color,
    restoreInk: Color,
    duration: NoteVisualDuration,
    dotted: Boolean = false,
) {
    if (hasBravura) {
        val glyph = when (duration) {
            NoteVisualDuration.WHOLE -> Smufl.REST_WHOLE
            NoteVisualDuration.HALF -> Smufl.REST_HALF
            NoteVisualDuration.QUARTER -> Smufl.REST_QUARTER
            NoteVisualDuration.EIGHTH -> Smufl.REST_EIGHTH
            NoteVisualDuration.SIXTEENTH -> Smufl.REST_SIXTEENTH
        }
        val baseline = if (duration == NoteVisualDuration.WHOLE) topY + staffSpacing else topY + staffSpacing * 2.0f
        musicPaint.textSize = staffSpacing * 3.9f
        musicPaint.color = color.toArgb()
        drawContext.canvas.nativeCanvas.drawText(glyph, x, baseline, musicPaint)
        musicPaint.color = restoreInk.toArgb()
    } else {
        val restW = staffSpacing * 0.72f
        val restH = staffSpacing * 0.34f
        drawRect(color = color, topLeft = Offset(x - restW / 2f, topY + staffSpacing * 2f - restH), size = Size(restW, restH))
    }
    if (dotted) {
        drawCircle(
            color = color,
            radius = (staffSpacing * 0.16f).coerceAtLeast(2.4f),
            center = Offset(x + staffSpacing * 0.78f, topY + staffSpacing * 1.5f),
        )
    }
}

internal fun DrawScope.drawNotehead(
    center: Offset,
    rx: Float,
    ry: Float,
    color: Color,
    hollowFill: Color,
    hollow: Boolean,
    tilted: Boolean,
) {
    val angle = if (tilted) -18f else 0f
    rotate(degrees = angle, pivot = center) {
        if (hollow) {
            drawOval(color = hollowFill, topLeft = Offset(center.x - rx, center.y - ry), size = Size(rx * 2f, ry * 2f))
            drawOval(color = color, topLeft = Offset(center.x - rx, center.y - ry), size = Size(rx * 2f, ry * 2f), style = Stroke(width = 2.8f))
        } else {
            drawOval(color = color, topLeft = Offset(center.x - rx, center.y - ry), size = Size(rx * 2f, ry * 2f))
        }
    }
}

internal fun DrawScope.drawFlag(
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
