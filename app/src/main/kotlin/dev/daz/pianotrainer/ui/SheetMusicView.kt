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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.daz.pianotrainer.score.MeasureInfo
import dev.daz.pianotrainer.score.MeasureRestPlanner
import dev.daz.pianotrainer.score.NotationMapper
import dev.daz.pianotrainer.score.NoteDurationClassifier
import dev.daz.pianotrainer.score.NoteEvent
import dev.daz.pianotrainer.score.NoteVisualDuration
import dev.daz.pianotrainer.score.PracticeSnapshot
import dev.daz.pianotrainer.score.PracticeStep
import dev.daz.pianotrainer.score.PreparedScore
import dev.daz.pianotrainer.score.StaffClef
import dev.daz.pianotrainer.score.SystemVerticalLayout
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Vertically scrollable sheet-music view made of stationary 4-measure grand-staff systems.
 * Engraved with the bundled Bravura SMuFL font via [SheetMusicDrawing.kt] and themed via [SheetMusicStyle.kt].
 */
@Composable
fun SheetMusicView(
    prepared: PreparedScore,
    steps: List<PracticeStep>,
    snapshot: PracticeSnapshot,
    modifier: Modifier = Modifier,
    measuresPerSystem: Int = 4,
    darkSheet: Boolean = false,
    isSelectingLoop: Boolean = false,
    pendingLoopRange: IntRange? = null,
    activeLoopRange: IntRange? = null,
    onMeasureTapped: ((Int) -> Unit)? = null,
    onNoteLongPressed: ((NoteEvent) -> Unit)? = null,
    onDoubleTap: (() -> Unit)? = null,
    onTripleTap: ((Int?) -> Unit)? = null,
) {
    val palette = if (darkSheet) DarkSheetPalette else LightSheetPalette
    if (steps.isEmpty()) {
        Box(modifier = modifier.fillMaxSize().background(palette.background))
        return
    }

    val context = LocalContext.current
    val bravuraTypeface = remember(context) {
        runCatching { Typeface.createFromAsset(context.assets, "fonts/Bravura.otf") }.getOrNull()
    }

    val measureNumbers = remember(prepared, steps) {
        val lastStepMeasure = steps.maxOfOrNull { it.measureNumber }
        if (lastStepMeasure != null && prepared.measures.isNotEmpty()) {
            prepared.measures
                .map { it.number }
                .takeWhile { it <= lastStepMeasure }
                .ifEmpty { steps.map { it.measureNumber }.distinct() }
        } else {
            steps.map { it.measureNumber }.distinct()
        }
    }
    val systems = remember(measureNumbers, measuresPerSystem) {
        measureNumbers.chunked(measuresPerSystem.coerceAtLeast(1))
    }
    val stepsByMeasure = remember(steps) { steps.groupBy { it.measureNumber } }
    val stepPositionByTick = remember(steps) {
        steps.withIndex().associate { (idx, s) -> s.startTick to idx }
    }
    val measureStartByNum = remember(prepared) {
        prepared.measures.associate { it.number to it.startTick }
    }

    val activeIdx = snapshot.stepIndex.coerceIn(0, steps.lastIndex)
    val activeMeasure = steps[activeIdx].measureNumber
    val activeSystemIdx = remember(systems, activeMeasure) {
        systems.indexOfFirst { activeMeasure in it }.coerceAtLeast(0)
    }

    val listState = rememberLazyListState()
    LaunchedEffect(activeSystemIdx, isSelectingLoop) {
        if (!isSelectingLoop && systems.isNotEmpty()) {
            val visibleIndices = listState.layoutInfo.visibleItemsInfo.map { it.index }
            if (activeSystemIdx !in visibleIndices) {
                listState.animateScrollToItem(activeSystemIdx)
            }
        }
    }

    val labelPaint = remember(palette) {
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = palette.label.toArgb()
            typeface = Typeface.create(Typeface.SERIF, Typeface.ITALIC)
        }
    }
    val timeSigPaint = remember(palette) {
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = palette.ink.toArgb()
            textAlign = Paint.Align.CENTER
            typeface = Typeface.create(Typeface.SERIF, Typeface.BOLD)
        }
    }
    val musicPaint = remember(bravuraTypeface, palette) {
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = palette.ink.toArgb()
            textAlign = Paint.Align.CENTER
            if (bravuraTypeface != null) typeface = bravuraTypeface
        }
    }
    val accidentalPaint = remember(bravuraTypeface) {
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            textAlign = Paint.Align.CENTER
            if (bravuraTypeface != null) typeface = bravuraTypeface
        }
    }
    val fingeringPaint = remember {
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            textAlign = Paint.Align.CENTER
            typeface = Typeface.create(Typeface.SERIF, Typeface.BOLD)
        }
    }
    val dynamicsPaint = remember(palette) {
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = palette.dynamics.toArgb()
            textAlign = Paint.Align.CENTER
            typeface = Typeface.create(Typeface.SERIF, Typeface.BOLD_ITALIC)
        }
    }

    LazyColumn(
        state = listState,
        modifier = modifier
            .fillMaxSize()
            .background(palette.background)
            .semantics {
                contentDescription = "Sheet music for ${prepared.score.title}, measure $activeMeasure"
            },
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
                measureStartByNum = measureStartByNum,
                activeIdx = activeIdx,
                snapshot = snapshot,
                palette = palette,
                hasBravura = bravuraTypeface != null,
                isSelectingLoop = isSelectingLoop,
                pendingLoopRange = pendingLoopRange,
                activeLoopRange = activeLoopRange,
                onMeasureTapped = onMeasureTapped,
                onNoteLongPressed = onNoteLongPressed,
                onDoubleTap = onDoubleTap,
                onTripleTap = onTripleTap,
                labelPaint = labelPaint,
                timeSigPaint = timeSigPaint,
                musicPaint = musicPaint,
                accidentalPaint = accidentalPaint,
                fingeringPaint = fingeringPaint,
                dynamicsPaint = dynamicsPaint,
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
    measureStartByNum: Map<Int, Long>,
    activeIdx: Int,
    snapshot: PracticeSnapshot,
    palette: SheetMusicPalette,
    hasBravura: Boolean,
    isSelectingLoop: Boolean,
    pendingLoopRange: IntRange?,
    activeLoopRange: IntRange?,
    onMeasureTapped: ((Int) -> Unit)?,
    onNoteLongPressed: ((NoteEvent) -> Unit)?,
    onDoubleTap: (() -> Unit)?,
    onTripleTap: ((Int?) -> Unit)?,
    labelPaint: Paint,
    timeSigPaint: Paint,
    musicPaint: Paint,
    accidentalPaint: Paint,
    fingeringPaint: Paint,
    dynamicsPaint: Paint,
) {
    val octavaByMeasure = remember(sysMeasures, stepsByMeasure) {
        val map = HashMap<Pair<Int, StaffClef>, Int>()
        for (mNum in sysMeasures) {
            map.putAll(NotationMapper.planOctavaShifts(stepsByMeasure[mNum].orEmpty(), mNum))
        }
        map
    }
    val verticalLayout = remember(sysMeasures, stepsByMeasure, octavaByMeasure) {
        val sysSteps = sysMeasures.flatMap { stepsByMeasure[it].orEmpty() }
        SystemVerticalLayout.compute(sysSteps, octavaByMeasure)
    }
    val density = LocalDensity.current
    val baseStaffSpacingPx = with(density) { 10.5.dp.toPx() }.coerceIn(11f, 22f)
    val rowHeightDp: Dp = with(density) {
        maxOf(216.dp.toPx(), verticalLayout.totalHeightSp * baseStaffSpacingPx).toDp()
    }
    val measureHitBoxes = remember { mutableListOf<Pair<Int, Rect>>() }
    val noteHitTargets = remember { mutableListOf<NoteHitTarget>() }
    val currentIsSelectingLoop by rememberUpdatedState(isSelectingLoop)
    val currentOnMeasureTapped by rememberUpdatedState(onMeasureTapped)
    val currentOnNoteLongPressed by rememberUpdatedState(onNoteLongPressed)
    val currentOnDoubleTap by rememberUpdatedState(onDoubleTap)
    val currentOnTripleTap by rememberUpdatedState(onTripleTap)
    val tapScope = rememberCoroutineScope()
    val maxMultiTapSlopPx = with(density) { 64.dp.toPx() }
    val tapState = remember {
        object {
            var count = 0
            var lastOffset = Offset.Zero
            var job: Job? = null
        }
    }

    Canvas(
        modifier = Modifier
            .fillMaxWidth()
            .height(rowHeightDp)
            .background(palette.background)
            .pointerInput(Unit) {
                detectTapGestures(
                    onTap = { offset ->
                        val hit = measureHitBoxes.firstOrNull { (_, rect) -> rect.contains(offset) }
                        if (currentIsSelectingLoop) {
                            tapState.job?.cancel()
                            tapState.count = 0
                            if (hit != null) currentOnMeasureTapped?.invoke(hit.first)
                            return@detectTapGestures
                        }

                        tapState.job?.cancel()
                        val withinSlop = tapState.count > 0 && (offset - tapState.lastOffset).getDistance() <= maxMultiTapSlopPx
                        tapState.count = if (withinSlop) tapState.count + 1 else 1
                        tapState.lastOffset = offset

                        if (tapState.count >= 3) {
                            tapState.count = 0
                            currentOnTripleTap?.invoke(hit?.first)
                        } else {
                            val expectedCount = tapState.count
                            val hitMeasure = hit?.first
                            tapState.job = tapScope.launch {
                                delay(260L)
                                tapState.count = 0
                                when (expectedCount) {
                                    1 -> if (hitMeasure != null) currentOnMeasureTapped?.invoke(hitMeasure)
                                    2 -> currentOnDoubleTap?.invoke()
                                }
                            }
                        }
                    },
                    onLongPress = { offset ->
                        val cb = currentOnNoteLongPressed ?: return@detectTapGestures
                        val nearest = noteHitTargets
                            .minByOrNull { (it.center - offset).getDistance() }
                            ?.takeIf { (it.center - offset).getDistance() <= it.radius }
                        if (nearest != null) cb(nearest.noteEvent)
                    },
                )
            },
    ) {
        val w = size.width
        val h = size.height
        measureHitBoxes.clear()
        noteHitTargets.clear()
        if (w <= 0f || h <= 0f) return@Canvas

        val staffSpacing = baseStaffSpacingPx
        val halfStep = staffSpacing / 2f
        val staffHeight = staffSpacing * 4f
        val interStaffGap = verticalLayout.interStaffGapSp * staffSpacing
        val grandHeight = staffHeight * 2f + interStaffGap
        val extraCenterOffset = ((h - verticalLayout.totalHeightSp * staffSpacing) / 2f).coerceAtLeast(0f)
        val trebleTopY = verticalLayout.topHeadroomSp * staffSpacing + extraCenterOffset
        val bassTopY = trebleTopY + staffHeight + interStaffGap
        val dynamicsY = trebleTopY + staffHeight + interStaffGap * 0.54f

        val leftMargin = (w * 0.03f).coerceIn(28f, 52f)
        val rightMargin = w - leftMargin
        val score = prepared.score
        val tpq = score.ticksPerQuarter.coerceAtLeast(1)
        val noteRx = staffSpacing * 0.60f
        val noteRy = staffSpacing * 0.43f
        val stemHeight = staffSpacing * 3.15f

        val firstMeasureTick = measureStartByNum[sysMeasures.first()] ?: 0L
        val sysKeySig = score.keySignatures.lastOrNull { it.tick <= firstMeasureTick } ?: score.initialKeySignature
        val sysTimeSig = score.timeSignatures.lastOrNull { it.tick <= firstMeasureTick } ?: score.initialTimeSignature

        fun yForDiatonic(diatonicIndex: Int, clef: StaffClef): Float {
            return if (clef == StaffClef.TREBLE) {
                (trebleTopY + staffHeight) - (diatonicIndex - NotationMapper.TREBLE_BOTTOM_LINE) * halfStep
            } else {
                (bassTopY + staffHeight) - (diatonicIndex - NotationMapper.BASS_BOTTOM_LINE) * halfStep
            }
        }

        drawSystemFrameAndClefs(leftMargin, rightMargin, trebleTopY, bassTopY, staffSpacing, staffHeight, palette, hasBravura, musicPaint)

        val headerX = drawSystemKeyAndTimeHeader(
            leftMargin, trebleTopY, bassTopY, staffSpacing, sysIdx,
            sysKeySig, sysTimeSig, hasBravura, musicPaint, timeSigPaint, ::yForDiatonic,
        )

        val contentWidth = (rightMargin - headerX).coerceAtLeast(100f)
        val measureWidth = contentWidth / measuresPerSystem.toFloat()

        var prevKeySig = sysKeySig
        var prevTimeSig = sysTimeSig
        val systemCurves = mutableListOf<CurveAnchor>()
        val sharpGlyph = if (hasBravura) Smufl.SHARP else "♯"
        val flatGlyph = if (hasBravura) Smufl.FLAT else "♭"
        val naturalGlyph = if (hasBravura) Smufl.NATURAL else "♮"
        val yOffset = if (hasBravura) 0f else staffSpacing * 0.52f
        val pedalY = (bassTopY + staffHeight + (verticalLayout.bottomHeadroomSp - 0.65f).coerceAtLeast(2.55f) * staffSpacing)
            .coerceAtMost(h - staffSpacing * 0.45f)
        val measureByNum = prepared.measures.associateBy { it.number }
        val measureLenByNum = prepared.measures.associate { it.number to it.lengthTicks }
        val repeatByNum = score.repeatInfos.associateBy { it.measureNumber }

        fun tickToSystemX(tick: Long): Float? {
            for (cIdx in sysMeasures.indices) {
                val mn = sysMeasures[cIdx]
                val ms = measureStartByNum[mn] ?: continue
                val ml = (measureLenByNum[mn] ?: (tpq.toLong() * 4L)).coerceAtLeast(1L)
                if (tick in ms..(ms + ml)) {
                    val mx = headerX + cIdx * measureWidth
                    val frac = ((tick - ms).toDouble() / ml.toDouble()).toFloat().coerceIn(0f, 1f)
                    return mx + staffSpacing * 1.1f + frac * (measureWidth - staffSpacing * 1.8f).coerceAtLeast(12f)
                }
            }
            return null
        }

        for (mCol in sysMeasures.indices) {
            val mNum = sysMeasures[mCol]
            val mStartX = headerX + mCol * measureWidth
            val mEndX = mStartX + measureWidth
            val mStartTick = measureStartByNum[mNum] ?: 0L
            val mKeySig = score.keySignatures.lastOrNull { it.tick <= mStartTick } ?: score.initialKeySignature
            val mTimeSig = score.timeSignatures.lastOrNull { it.tick <= mStartTick } ?: score.initialTimeSignature

            val mRect = Rect(
                left = mStartX,
                top = trebleTopY - staffSpacing * 1.15f,
                right = mEndX,
                bottom = bassTopY + staffHeight + staffSpacing * 1.15f,
            )
            measureHitBoxes.add(mNum to mRect)

            val isPendingBar = isSelectingLoop && pendingLoopRange != null && mNum in pendingLoopRange
            val isActiveLoopBar = !isSelectingLoop && activeLoopRange != null && mNum in activeLoopRange
            if (isPendingBar) {
                drawRect(palette.loopPendingFill, mRect.topLeft, mRect.size)
                drawRect(palette.loopPendingBorder, mRect.topLeft, mRect.size, style = Stroke(width = 3f))
            } else if (isActiveLoopBar) {
                drawRect(palette.loopActiveFill, mRect.topLeft, mRect.size)
                drawRect(palette.loopActiveBorder.copy(alpha = 0.65f), mRect.topLeft, mRect.size, style = Stroke(width = 2f))
            }

            labelPaint.textSize = (staffSpacing * 1.05f).coerceIn(15f, 22f)
            drawContext.canvas.nativeCanvas.drawText(mNum.toString(), mStartX + 6f, trebleTopY - staffSpacing * 0.55f, labelPaint)

            val repInfo = repeatByNum[mNum]
            drawMeasureBarlinesAndVolta(
                mStartX, mEndX, mCol, mNum, lastMeasureNumber,
                trebleTopY, bassTopY, staffSpacing, staffHeight, repInfo, palette, labelPaint,
            )

            // Inline mid-piece key / time signature changes
            var noteAreaStart = mStartX + staffSpacing * (if (repInfo?.repeatStart == true) 2.1f else 1.25f)
            if (mCol > 0 && mKeySig.sharpsFlats != prevKeySig.sharpsFlats) {
                val inlineGlyph = if (mKeySig.sharpsFlats > 0) sharpGlyph else flatGlyph
                musicPaint.textSize = if (hasBravura) staffSpacing * 3.4f else staffSpacing * 1.65f
                val tk = NotationMapper.keySignaturePositions(mKeySig.sharpsFlats, StaffClef.TREBLE)
                val bk = NotationMapper.keySignaturePositions(mKeySig.sharpsFlats, StaffClef.BASS)
                for (k in tk.indices) {
                    val x = noteAreaStart + k * (staffSpacing * 0.68f)
                    drawContext.canvas.nativeCanvas.drawText(inlineGlyph, x, yForDiatonic(tk[k], StaffClef.TREBLE) + yOffset, musicPaint)
                    drawContext.canvas.nativeCanvas.drawText(inlineGlyph, x, yForDiatonic(bk[k], StaffClef.BASS) + yOffset, musicPaint)
                }
                noteAreaStart += tk.size * (staffSpacing * 0.68f) + staffSpacing * 0.6f
            }
            if (mCol > 0 && (mTimeSig.numerator != prevTimeSig.numerator || mTimeSig.denominator != prevTimeSig.denominator)) {
                timeSigPaint.textSize = staffSpacing * 2.0f
                for (topY in listOf(trebleTopY, bassTopY)) {
                    drawContext.canvas.nativeCanvas.drawText(mTimeSig.numerator.toString(), noteAreaStart, topY + staffSpacing * 1.78f, timeSigPaint)
                    drawContext.canvas.nativeCanvas.drawText(mTimeSig.denominator.toString(), noteAreaStart, topY + staffSpacing * 3.78f, timeSigPaint)
                }
                noteAreaStart += staffSpacing * 1.4f
            }
            prevKeySig = mKeySig
            prevTimeSig = mTimeSig

            val measureSteps = stepsByMeasure[mNum].orEmpty()
            val midX = mStartX + measureWidth / 2f

            fun drawWholeMeasureRest(topY: Float, alpha: Float = 1f) {
                if (hasBravura) {
                    musicPaint.textSize = staffSpacing * 3.9f
                    musicPaint.color = palette.ink.copy(alpha = alpha).toArgb()
                    drawContext.canvas.nativeCanvas.drawText(Smufl.REST_WHOLE, midX, topY + staffSpacing, musicPaint)
                    musicPaint.color = palette.ink.toArgb()
                } else {
                    drawRect(palette.ink.copy(alpha = alpha), Offset(midX - staffSpacing * 0.58f, topY + staffSpacing), Size(staffSpacing * 1.15f, staffSpacing * 0.46f))
                }
            }

            if (measureSteps.isEmpty()) {
                drawWholeMeasureRest(trebleTopY)
                drawWholeMeasureRest(bassTopY)
                continue
            }

            val mLengthTicks = (measureLenByNum[mNum] ?: ((tpq.toLong() * 4L * mTimeSig.numerator.toLong()) / mTimeSig.denominator.coerceAtLeast(1).toLong())).coerceAtLeast(1L)
            val mInfo = measureByNum[mNum] ?: MeasureInfo(mNum, mStartTick, mLengthTicks, mTimeSig)
            val innerW = (mEndX - staffSpacing * 1.1f - noteAreaStart).coerceAtLeast(24f)
            val leftPad = (staffSpacing * 0.45f).coerceAtMost(innerW * 0.12f)
            val rightPad = (staffSpacing * 0.9f).coerceAtMost(innerW * 0.18f)
            val usableW = (innerW - leftPad - rightPad).coerceAtLeast(12f)

            fun tickToMeasureX(tick: Long): Float {
                val frac = ((tick - mStartTick).toDouble() / mLengthTicks.toDouble()).toFloat().coerceIn(0f, 1f)
                return noteAreaStart + leftPad + frac * usableW
            }

            val stepXs = FloatArray(measureSteps.size) { i -> tickToMeasureX(measureSteps[i].startTick) }
            if (stepXs.size > 1) {
                val minGap = minOf(staffSpacing * 2.0f, usableW / stepXs.size.toFloat())
                for (i in 1 until stepXs.size) {
                    if (stepXs[i] - stepXs[i - 1] < minGap) {
                        stepXs[i] = stepXs[i - 1] + minGap
                    }
                }
                val maxAllowed = noteAreaStart + leftPad + usableW
                if (stepXs.last() > maxAllowed) {
                    val overflow = stepXs.last() - maxAllowed
                    for (i in stepXs.indices) {
                        stepXs[i] = (stepXs[i] - overflow).coerceAtLeast(noteAreaStart + leftPad)
                    }
                }
            }

            val trebleRests = MeasureRestPlanner.planForMeasure(mInfo, measureSteps, StaffClef.TREBLE, tpq)
            val bassRests = MeasureRestPlanner.planForMeasure(mInfo, measureSteps, StaffClef.BASS, tpq)
            for (r in trebleRests) {
                if (r.isWholeMeasure) drawWholeMeasureRest(trebleTopY, alpha = 0.85f)
                else drawInlineRest(trebleTopY, staffSpacing, tickToMeasureX(r.startTick), hasBravura, musicPaint, palette.ink.copy(alpha = 0.68f), palette.ink, r.duration, r.dotted)
            }
            for (r in bassRests) {
                if (r.isWholeMeasure) drawWholeMeasureRest(bassTopY, alpha = 0.85f)
                else drawInlineRest(bassTopY, staffSpacing, tickToMeasureX(r.startTick), hasBravura, musicPaint, palette.ink.copy(alpha = 0.68f), palette.ink, r.duration, r.dotted)
            }

            val beamAnchors = mutableListOf<StemAnchor>()
            val drawnDynamics = HashSet<Long>()
            val trebleShift = octavaByMeasure[mNum to StaffClef.TREBLE] ?: 0
            val bassShift = octavaByMeasure[mNum to StaffClef.BASS] ?: 0
            drawOctavaBrackets(trebleShift, bassShift, noteAreaStart, mEndX, trebleTopY, bassTopY, staffSpacing, staffHeight, palette, labelPaint)

            for (localIdx in measureSteps.indices) {
                val step = measureSteps[localIdx]
                val x = stepXs[localIdx]
                val stepPos = stepPositionByTick[step.startTick] ?: -1
                val isActive = stepPos == activeIdx && !snapshot.isComplete
                val isCompleted = stepPos < activeIdx || snapshot.isComplete
                if (isActive) {
                    val cursorW = (innerW / measureSteps.size.coerceAtLeast(2)).coerceIn(staffSpacing * 1.8f, staffSpacing * 3.0f)
                    drawRect(
                        color = palette.playheadBg,
                        topLeft = Offset(x - cursorW / 2f, trebleTopY - staffSpacing * 0.9f),
                        size = Size(cursorW, grandHeight + staffSpacing * 1.8f),
                    )
                }

                val nextTick = measureSteps.getOrNull(localIdx + 1)?.startTick ?: (mStartTick + tpq * 16L)
                val dyn = score.dynamics.firstOrNull { d -> d.tick >= step.startTick && d.tick < nextTick && d.tick !in drawnDynamics }
                if (dyn != null) {
                    drawnDynamics.add(dyn.tick)
                    dynamicsPaint.textSize = (staffSpacing * 1.45f).coerceIn(18f, 26f)
                    drawContext.canvas.nativeCanvas.drawText(dyn.label, x, dynamicsY, dynamicsPaint)
                }

                val beatTicks = if (mTimeSig.denominator == 8 && mTimeSig.numerator % 3 == 0) {
                    (tpq.toLong() * 3L) / 2L
                } else {
                    ((tpq.toLong() * 4L) / mTimeSig.denominator.coerceAtLeast(1)).coerceAtLeast(1L)
                }
                val beatBucket = ((step.startTick - mStartTick) / beatTicks).toInt()
                val shortNotesByClef = HashMap<StaffClef, MutableList<StemAnchor>>()
                val stemUpByClef = HashMap<StaffClef, Boolean>()
                val noteOffsetsByClef = HashMap<StaffClef, Map<Int, Float>>()
                val hasMultiVoiceByClef = HashMap<StaffClef, Boolean>()

                for (clef in listOf(StaffClef.TREBLE, StaffClef.BASS)) {
                    val clefNotes = step.notes.filter { it.clef == clef }
                    if (clefNotes.isEmpty()) continue
                    hasMultiVoiceByClef[clef] = clefNotes.map { it.event.voice }.distinct().size >= 2
                    val shift = if (clef == StaffClef.TREBLE) trebleShift else bassShift
                    val midLine = if (clef == StaffClef.TREBLE) NotationMapper.TREBLE_BOTTOM_LINE + 4 else NotationMapper.BASS_BOTTOM_LINE + 4
                    val diatonics = clefNotes.map { it.spelled.diatonicIndex + shift }
                    val clefStemUp = diatonics.map { it - midLine }.average() < 0.0
                    stemUpByClef[clef] = clefStemUp
                    noteOffsetsByClef[clef] = NotationMapper.computeChordNoteheadOffsets(diatonics, clefStemUp)
                }

                val graceNotesHere = prepared.steps
                    .firstOrNull { it.startTick == step.startTick }
                    ?.notes
                    ?.filter { it.event.isGrace }
                    .orEmpty()
                if (graceNotesHere.isNotEmpty()) {
                    drawGraceNotes(graceNotesHere, x, trebleShift, bassShift, staffSpacing, noteRx, noteRy, stemHeight, palette, ::yForDiatonic)
                }

                for (note in step.notes) {
                    val shift = if (note.clef == StaffClef.TREBLE) trebleShift else bassShift
                    val drawDiatonic = note.spelled.diatonicIndex + shift
                    val y = yForDiatonic(drawDiatonic, note.clef)
                    val noteOffsetUnits = noteOffsetsByClef[note.clef]?.get(drawDiatonic) ?: 0f
                    val noteX = x + noteOffsetUnits * noteRx * 1.85f
                    noteHitTargets.add(NoteHitTarget(note.event, Offset(noteX, y), radius = staffSpacing * 2.2f))
                    val color = when {
                        isCompleted -> palette.noteCompleted
                        isActive && note.event.pitch in snapshot.matchedPitches -> palette.noteCorrect
                        isActive -> palette.noteExpected
                        else -> palette.ink
                    }

                    val shape = NoteDurationClassifier.classify(note.event.durationTicks, tpq)
                    for (lPos in NotationMapper.ledgerLinePositions(drawDiatonic, note.clef)) {
                        val ly = yForDiatonic(lPos, note.clef)
                        drawLine(if (isActive) color else palette.staffLine, Offset(noteX - noteRx * 1.55f, ly), Offset(noteX + noteRx * 1.55f, ly), strokeWidth = 1.9f)
                    }

                    if (note.spelled.showAccidental) {
                        accidentalPaint.textSize = if (hasBravura) staffSpacing * 3.7f else staffSpacing * 1.7f
                        accidentalPaint.color = color.toArgb()
                        val sym = when {
                            note.spelled.accidental > 0 -> sharpGlyph
                            note.spelled.accidental < 0 -> flatGlyph
                            else -> naturalGlyph
                        }
                        val ayOff = if (hasBravura) 0f else staffSpacing * 0.5f
                        drawContext.canvas.nativeCanvas.drawText(sym, minOf(x, noteX) - noteRx * 1.95f, y + ayOff, accidentalPaint)
                    }

                    drawNotehead(Offset(noteX, y), if (shape.isHollow) noteRx * 1.08f else noteRx, noteRy, color, palette.background, shape.isHollow, shape.hasStem)

                    if (shape.dotted) {
                        drawCircle(color, radius = (staffSpacing * 0.16f).coerceAtLeast(2.5f), center = Offset(maxOf(x, noteX) + noteRx * 1.75f, y - staffSpacing * 0.15f))
                    }

                    val stemUp = if (hasMultiVoiceByClef[note.clef] == true) {
                        note.event.voice == 1
                    } else {
                        stemUpByClef[note.clef] ?: (drawDiatonic < (if (note.clef == StaffClef.TREBLE) NotationMapper.TREBLE_BOTTOM_LINE + 4 else NotationMapper.BASS_BOTTOM_LINE + 4))
                    }

                    if (note.event.tieStart || note.event.slurStart || note.event.slurEnd) {
                        systemCurves.add(CurveAnchor(note.clef, note.event.pitch, noteX, y, !stemUp, note.event.tieStart, note.event.slurStart, note.event.slurEnd))
                    }

                    if (shape.hasStem) {
                        val stemX = if (stemUp) x + noteRx - 1.2f else x - noteRx + 1.2f
                        if (shape.duration == NoteVisualDuration.EIGHTH || shape.duration == NoteVisualDuration.SIXTEENTH) {
                            shortNotesByClef.getOrPut(note.clef) { mutableListOf() }
                                .add(StemAnchor(stepPos, note.clef, x, stemX, y, stemUp, beatBucket, shape.duration, color, shape.triplet))
                        } else {
                            drawLine(color, Offset(stemX, y), Offset(stemX, if (stemUp) y - stemHeight else y + stemHeight), strokeWidth = 2.3f)
                        }
                    }
                }

                for ((_, list) in shortNotesByClef) {
                    val primary = if (list.first().stemUp) list.minBy { it.noteY } else list.maxBy { it.noteY }
                    beamAnchors.add(primary)
                    if (list.size > 1) {
                        drawLine(primary.color, Offset(primary.stemX, list.minOf { it.noteY }), Offset(primary.stemX, list.maxOf { it.noteY }), strokeWidth = 2.3f)
                    }
                }

                drawStepArticulationsAndOrnaments(
                    step, x, trebleShift, bassShift, trebleTopY, bassTopY, staffSpacing,
                    stemUpByClef, isActive, isCompleted, hasBravura, palette, musicPaint, labelPaint, ::yForDiatonic,
                )

                // Fingering numbers (1–5)
                val trebleFingerings = step.notes.filter { it.clef == StaffClef.TREBLE && it.event.fingering != null }.sortedByDescending { it.event.pitch }
                val bassFingerings = step.notes.filter { it.clef == StaffClef.BASS && it.event.fingering != null }.sortedBy { it.event.pitch }
                fingeringPaint.textSize = (staffSpacing * 1.15f).coerceIn(14f, 21f)
                fingeringPaint.color = when {
                    isActive -> palette.noteExpected.toArgb()
                    isCompleted -> palette.noteCompleted.toArgb()
                    else -> palette.fingeringDefault.toArgb()
                }
                val trebleTopNoteY = trebleFingerings.firstOrNull()?.let { yForDiatonic(it.spelled.diatonicIndex + trebleShift, StaffClef.TREBLE) } ?: trebleTopY
                val trebleBaseY = minOf(trebleTopY - staffSpacing * 0.65f, trebleTopNoteY - staffSpacing * 1.1f)
                trebleFingerings.forEachIndexed { fIdx, fn ->
                    drawContext.canvas.nativeCanvas.drawText(fn.event.fingering.toString(), x, trebleBaseY - fIdx * (staffSpacing * 1.1f), fingeringPaint)
                }
                val bassBottomNoteY = bassFingerings.firstOrNull()?.let { yForDiatonic(it.spelled.diatonicIndex + bassShift, StaffClef.BASS) } ?: (bassTopY + staffHeight)
                val bassBaseY = maxOf(bassTopY + staffHeight + staffSpacing * 1.45f, bassBottomNoteY + staffSpacing * 1.85f)
                bassFingerings.forEachIndexed { fIdx, fn ->
                    drawContext.canvas.nativeCanvas.drawText(fn.event.fingering.toString(), x, bassBaseY + fIdx * (staffSpacing * 1.1f), fingeringPaint)
                }

                // Wrong pressed keys as red ghost noteheads on the current step column
                if (isActive && snapshot.wrongPitches.isNotEmpty()) {
                    for (wrongPitch in snapshot.wrongPitches) {
                        val wrongClef = if (wrongPitch < 60) StaffClef.BASS else StaffClef.TREBLE
                        val spelled = NotationMapper.spellPitch(wrongPitch, mKeySig.sharpsFlats)
                        val wy = yForDiatonic(spelled.diatonicIndex, wrongClef)
                        for (lPos in NotationMapper.ledgerLinePositions(spelled.diatonicIndex, wrongClef)) {
                            val ly = yForDiatonic(lPos, wrongClef)
                            drawLine(palette.noteWrong.copy(alpha = 0.85f), Offset(x - noteRx * 1.55f, ly), Offset(x + noteRx * 1.55f, ly), strokeWidth = 1.9f)
                        }
                        drawNotehead(Offset(x, wy), noteRx, noteRy, palette.noteWrong, palette.background, hollow = false, tilted = true)
                    }
                }
            }

            drawBeamGroups(beamAnchors, stemHeight, staffSpacing, activeIdx, snapshot.isComplete, palette, labelPaint)
        }

        drawTiesAndSlurs(systemCurves, noteRx, noteRy, staffSpacing, palette)

        val sysStartTick = measureStartByNum[sysMeasures.first()] ?: 0L
        val lastM = sysMeasures.last()
        val sysEndTick = (measureStartByNum[lastM] ?: sysStartTick) + (measureLenByNum[lastM] ?: (tpq.toLong() * 4L))
        drawHairpins(score.hairpins, sysStartTick, sysEndTick, headerX, headerX + sysMeasures.size * measureWidth, dynamicsY, staffSpacing, palette, ::tickToSystemX)
        drawPedalMarkings(score.pedalMarkings, sysStartTick, sysEndTick, headerX, rightMargin, pedalY, staffSpacing, hasBravura, palette, musicPaint, ::tickToSystemX)
    }
}
