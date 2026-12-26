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
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.daz.pianotrainer.score.MeasureInfo
import dev.daz.pianotrainer.score.MeasureRestPlanner
import dev.daz.pianotrainer.score.NotationMapper
import dev.daz.pianotrainer.score.NoteDurationClassifier
import dev.daz.pianotrainer.score.NoteVisualDuration
import dev.daz.pianotrainer.score.PracticeSnapshot
import dev.daz.pianotrainer.score.PracticeStep
import dev.daz.pianotrainer.score.PreparedScore
import dev.daz.pianotrainer.score.StaffClef
import dev.daz.pianotrainer.score.SystemVerticalLayout

private data class SheetMusicPalette(
    val background: Color,
    val ink: Color,
    val staffLine: Color,
    val barLine: Color,
    val label: Color,
    val dynamics: Color,
    val fingeringDefault: Color,
    val pedal: Color,
    val noteCompleted: Color,
    val noteExpected: Color,
    val noteCorrect: Color,
    val noteWrong: Color,
    val playheadBg: Color,
    val loopPendingFill: Color,
    val loopPendingBorder: Color,
    val loopActiveFill: Color,
    val loopActiveBorder: Color,
)

// Real printed sheet-music paper palette
private val LightSheetPalette = SheetMusicPalette(
    background = Color(0xFFFAF8F3),
    ink = Color(0xFF181A1F),
    staffLine = Color(0xFF2D3138),
    barLine = Color(0xFF181A1F),
    label = Color(0xFF5C626E),
    dynamics = Color(0xFF22262E),
    fingeringDefault = Color(0xFF2A2E36),
    pedal = Color(0xFF242830),
    noteCompleted = Color(0xFF9AA2AE),
    noteExpected = Color(0xFF1D6FE0),
    noteCorrect = Color(0xFF1E9E5A),
    noteWrong = Color(0xFFD93838),
    playheadBg = Color(0x181D6FE0),
    loopPendingFill = Color(0x2BE6A817),
    loopPendingBorder = Color(0xFFC98A00),
    loopActiveFill = Color(0x181E9E5A),
    loopActiveBorder = Color(0xFF1E9E5A),
)

// Low-glare dark slate music-stand palette for dim rooms
private val DarkSheetPalette = SheetMusicPalette(
    background = Color(0xFF141820),
    ink = Color(0xFFECEFF4),
    staffLine = Color(0xFF6B7485),
    barLine = Color(0xFFB8C0CE),
    label = Color(0xFF9AA3B2),
    dynamics = Color(0xFFD8DEE9),
    fingeringDefault = Color(0xFFC8D0DE),
    pedal = Color(0xFFD0D6E2),
    noteCompleted = Color(0xFF5D6676),
    noteExpected = Color(0xFF66B2FF),
    noteCorrect = Color(0xFF4CD68A),
    noteWrong = Color(0xFFFF6B6B),
    playheadBg = Color(0x2866B2FF),
    loopPendingFill = Color(0x30F0C35E),
    loopPendingBorder = Color(0xFFF0C35E),
    loopActiveFill = Color(0x224CD68A),
    loopActiveBorder = Color(0xFF4CD68A),
)

// Bravura SMuFL codepoints
private object Smufl {
    const val TREBLE_CLEF = "\uE050"
    const val BASS_CLEF = "\uE062"
    const val FLAT = "\uE260"
    const val NATURAL = "\uE261"
    const val SHARP = "\uE262"
    const val REST_WHOLE = "\uE4E3"
    const val REST_HALF = "\uE4E4"
    const val REST_QUARTER = "\uE4E5"
    const val REST_EIGHTH = "\uE4E6"
    const val REST_SIXTEENTH = "\uE4E7"
    const val PEDAL_DOWN = "\uE650"
    const val PEDAL_UP = "\uE655"
    const val ACCENT_ABOVE = "\uE4A0"
    const val ACCENT_BELOW = "\uE4A1"
    const val FERMATA_ABOVE = "\uE4C0"
    const val FERMATA_BELOW = "\uE4C1"
    const val ORNAMENT_TRILL = "\uE566"
    const val ORNAMENT_MORDENT = "\uE56C"
}

private data class NoteHitTarget(
    val noteEvent: dev.daz.pianotrainer.score.NoteEvent,
    val center: Offset,
    val radius: Float,
)

private data class CurveAnchor(
    val clef: StaffClef,
    val pitch: Int,
    val x: Float,
    val y: Float,
    val above: Boolean,
    val tieStart: Boolean,
    val slurStart: Boolean,
    val slurEnd: Boolean,
)

private data class StemAnchor(
    val stepIndex: Int,
    val clef: StaffClef,
    val x: Float,
    val stemX: Float,
    val noteY: Float,
    val stemUp: Boolean,
    val beatBucket: Int,
    val duration: NoteVisualDuration,
    val color: Color,
    val triplet: Boolean = false,
)

/**
 * Vertically scrollable sheet-music view made of stationary 4-measure grand-staff systems.
 * Engraved with the bundled Bravura SMuFL font, eighth/sixteenth beaming, SMuFL rests,
 * mid-piece key/time changes, dynamics, fingering numbers (1–5), and live right/wrong feedback.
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
    onNoteLongPressed: ((dev.daz.pianotrainer.score.NoteEvent) -> Unit)? = null,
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
            .background(palette.background),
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
    onNoteLongPressed: ((dev.daz.pianotrainer.score.NoteEvent) -> Unit)?,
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

        // Left brace bar, right ending bar, and 5 lines for treble & bass staves.
        drawLine(palette.barLine, Offset(leftMargin, trebleTopY), Offset(leftMargin, bassTopY + staffHeight), strokeWidth = 4.5f)
        drawLine(palette.barLine, Offset(rightMargin, trebleTopY), Offset(rightMargin, bassTopY + staffHeight), strokeWidth = 2.4f)
        for (line in 0..4) {
            val ty = trebleTopY + line * staffSpacing
            val by = bassTopY + line * staffSpacing
            drawLine(palette.staffLine, Offset(leftMargin, ty), Offset(rightMargin, ty), strokeWidth = 1.5f)
            drawLine(palette.staffLine, Offset(leftMargin, by), Offset(rightMargin, by), strokeWidth = 1.5f)
        }

        // Clefs (Bravura SMuFL glyphs sit on exact musical baselines: G4 line = index 3, F3 line = index 1)
        musicPaint.color = palette.ink.toArgb()
        if (hasBravura) {
            musicPaint.textSize = staffSpacing * 4.0f
            drawContext.canvas.nativeCanvas.drawText(
                Smufl.TREBLE_CLEF,
                leftMargin + staffSpacing * 1.5f,
                trebleTopY + staffSpacing * 3.0f, // G4 line
                musicPaint,
            )
            drawContext.canvas.nativeCanvas.drawText(
                Smufl.BASS_CLEF,
                leftMargin + staffSpacing * 1.5f,
                bassTopY + staffSpacing * 1.0f, // F3 line
                musicPaint,
            )
        } else {
            musicPaint.textSize = staffSpacing * 4.6f
            drawContext.canvas.nativeCanvas.drawText("\uD834\uDD1E", leftMargin + staffSpacing * 1.5f, trebleTopY + staffHeight * 0.96f, musicPaint)
            musicPaint.textSize = staffSpacing * 3.7f
            drawContext.canvas.nativeCanvas.drawText("\uD834\uDD22", leftMargin + staffSpacing * 1.5f, bassTopY + staffHeight * 0.78f, musicPaint)
        }

        // Key signature on system header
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

        // Time signature on first system only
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

        val contentWidth = (rightMargin - headerX).coerceAtLeast(100f)
        val measureWidth = contentWidth / measuresPerSystem.toFloat()

        var prevKeySig = sysKeySig
        var prevTimeSig = sysTimeSig
        val systemCurves = mutableListOf<CurveAnchor>()
        val naturalGlyph = if (hasBravura) Smufl.NATURAL else "♮"
        val pedalY = (bassTopY + staffHeight + (verticalLayout.bottomHeadroomSp - 0.65f).coerceAtLeast(2.55f) * staffSpacing)
            .coerceAtMost(h - staffSpacing * 0.45f)
        val pedalDownGlyph = if (hasBravura) Smufl.PEDAL_DOWN else "Ped."
        val pedalUpGlyph = if (hasBravura) Smufl.PEDAL_UP else "*"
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

            // Loop highlights
            val isPendingBar = isSelectingLoop && pendingLoopRange != null && mNum in pendingLoopRange
            val isActiveLoopBar = !isSelectingLoop && activeLoopRange != null && mNum in activeLoopRange
            if (isPendingBar) {
                drawRect(color = palette.loopPendingFill, topLeft = mRect.topLeft, size = mRect.size)
                drawRect(color = palette.loopPendingBorder, topLeft = mRect.topLeft, size = mRect.size, style = Stroke(width = 3f))
            } else if (isActiveLoopBar) {
                drawRect(color = palette.loopActiveFill, topLeft = mRect.topLeft, size = mRect.size)
                drawRect(color = palette.loopActiveBorder.copy(alpha = 0.65f), topLeft = mRect.topLeft, size = mRect.size, style = Stroke(width = 2f))
            }

            // Measure number
            labelPaint.textSize = (staffSpacing * 1.05f).coerceIn(15f, 22f)
            drawContext.canvas.nativeCanvas.drawText(mNum.toString(), mStartX + 6f, trebleTopY - staffSpacing * 0.55f, labelPaint)

            val repInfo = repeatByNum[mNum]
            val dotR = (staffSpacing * 0.17f).coerceAtLeast(2.4f)

            // Repeat start barline (|:) at start of measure
            if (repInfo?.repeatStart == true) {
                drawLine(palette.barLine, Offset(mStartX + 2.5f, trebleTopY), Offset(mStartX + 2.5f, bassTopY + staffHeight), strokeWidth = 5.0f)
                drawLine(palette.barLine, Offset(mStartX + 9.5f, trebleTopY), Offset(mStartX + 9.5f, bassTopY + staffHeight), strokeWidth = 1.8f)
                val dotX = mStartX + 15.5f
                for (topY in listOf(trebleTopY, bassTopY)) {
                    drawCircle(palette.barLine, radius = dotR, center = Offset(dotX, topY + staffSpacing * 1.5f))
                    drawCircle(palette.barLine, radius = dotR, center = Offset(dotX, topY + staffSpacing * 2.5f))
                }
            }

            // Barline (or repeat end :|) at end of measure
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

            // Volta (1st / 2nd ending) bracket above the treble staff
            val voltaLabel = repInfo?.voltaLabel
            if (voltaLabel != null) {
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

            // Whole-measure rest helper using Bravura SMuFL glyphs (or crisp fallback bar)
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

            // Compute rhythmic X positions for all steps in the measure, nudging only if consecutive steps would collide.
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

            // Render accurate per-staff rests (whole-measure, leading, mid-bar, and trailing gaps).
            val trebleRests = MeasureRestPlanner.planForMeasure(mInfo, measureSteps, StaffClef.TREBLE, tpq)
            val bassRests = MeasureRestPlanner.planForMeasure(mInfo, measureSteps, StaffClef.BASS, tpq)
            for (r in trebleRests) {
                if (r.isWholeMeasure) {
                    drawWholeMeasureRest(trebleTopY, alpha = 0.85f)
                } else {
                    drawInlineRest(trebleTopY, staffSpacing, tickToMeasureX(r.startTick), hasBravura, musicPaint, palette.ink.copy(alpha = 0.68f), palette.ink, r.duration, r.dotted)
                }
            }
            for (r in bassRests) {
                if (r.isWholeMeasure) {
                    drawWholeMeasureRest(bassTopY, alpha = 0.85f)
                } else {
                    drawInlineRest(bassTopY, staffSpacing, tickToMeasureX(r.startTick), hasBravura, musicPaint, palette.ink.copy(alpha = 0.68f), palette.ink, r.duration, r.dotted)
                }
            }

            // Collect short-note stem anchors to draw clean angled beams per beat & clef.
            val beamAnchors = mutableListOf<StemAnchor>()
            val drawnDynamics = HashSet<Long>()
            val trebleShift = octavaByMeasure[mNum to StaffClef.TREBLE] ?: 0
            val bassShift = octavaByMeasure[mNum to StaffClef.BASS] ?: 0

            // Draw 8va / 8vb octave bracket when active for this measure & clef.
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

            for (localIdx in measureSteps.indices) {
                val step = measureSteps[localIdx]
                val x = stepXs[localIdx]

                val stepPos = stepPositionByTick[step.startTick] ?: -1
                val isActive = stepPos == activeIdx && !snapshot.isComplete
                if (isActive) {
                    val cursorW = (innerW / measureSteps.size.coerceAtLeast(2)).coerceIn(staffSpacing * 1.8f, staffSpacing * 3.0f)
                    drawRect(
                        color = palette.playheadBg,
                        topLeft = Offset(x - cursorW / 2f, trebleTopY - staffSpacing * 0.9f),
                        size = Size(cursorW, grandHeight + staffSpacing * 1.8f),
                    )
                }

                // Draw any MusicXML dynamic marking (p, mf, f, etc.) anchored near this step.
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

                // Precompute per-clef stem direction and second-interval chord notehead offsets.
                val stemUpByClef = HashMap<StaffClef, Boolean>()
                val noteOffsetsByClef = HashMap<StaffClef, Map<Int, Float>>()
                val hasMultiVoiceByClef = HashMap<StaffClef, Boolean>()
                for (clef in listOf(StaffClef.TREBLE, StaffClef.BASS)) {
                    val clefNotes = step.notes.filter { it.clef == clef }
                    if (clefNotes.isEmpty()) continue
                    val distinctVoices = clefNotes.map { it.event.voice }.distinct()
                    hasMultiVoiceByClef[clef] = distinctVoices.size >= 2
                    val shift = if (clef == StaffClef.TREBLE) trebleShift else bassShift
                    val midLine = if (clef == StaffClef.TREBLE) {
                        NotationMapper.TREBLE_BOTTOM_LINE + 4
                    } else {
                        NotationMapper.BASS_BOTTOM_LINE + 4
                    }
                    val diatonics = clefNotes.map { it.spelled.diatonicIndex + shift }
                    val avgDist = diatonics.map { it - midLine }.average()
                    val clefStemUp = avgDist < 0.0
                    stemUpByClef[clef] = clefStemUp
                    noteOffsetsByClef[clef] = NotationMapper.computeChordNoteheadOffsets(diatonics, clefStemUp)
                }

                // Draw cue-sized slashed grace notes belonging to this step tick (from prepared.steps).
                val graceNotesHere = prepared.steps
                    .firstOrNull { it.startTick == step.startTick }
                    ?.notes
                    ?.filter { it.event.isGrace }
                    .orEmpty()
                if (graceNotesHere.isNotEmpty()) {
                    graceNotesHere.forEachIndexed { gIdx, gn ->
                        val gShift = if (gn.clef == StaffClef.TREBLE) trebleShift else bassShift
                        val gDiat = gn.spelled.diatonicIndex + gShift
                        val gy = yForDiatonic(gDiat, gn.clef)
                        val gx = x - staffSpacing * (1.85f + (graceNotesHere.lastIndex - gIdx) * 1.15f)
                        val gRx = noteRx * 0.62f
                        val gRy = noteRy * 0.62f
                        drawNotehead(Offset(gx, gy), gRx, gRy, palette.ink.copy(alpha = 0.85f), palette.background, hollow = false, tilted = true)
                        val gStemX = gx + gRx - 0.8f
                        val gStemTop = gy - stemHeight * 0.62f
                        drawLine(palette.ink.copy(alpha = 0.85f), Offset(gStemX, gy), Offset(gStemX, gStemTop), strokeWidth = 1.6f)
                        // Diagonal acciaccatura slash
                        drawLine(palette.ink.copy(alpha = 0.85f), Offset(gStemX - gRx * 0.9f, gStemTop + staffSpacing * 0.95f), Offset(gStemX + gRx * 1.1f, gStemTop + staffSpacing * 0.25f), strokeWidth = 1.5f)
                    }
                }

                for (note in step.notes) {
                    val shift = if (note.clef == StaffClef.TREBLE) trebleShift else bassShift
                    val drawDiatonic = note.spelled.diatonicIndex + shift
                    val y = yForDiatonic(drawDiatonic, note.clef)
                    val noteOffsetUnits = noteOffsetsByClef[note.clef]?.get(drawDiatonic) ?: 0f
                    val noteX = x + noteOffsetUnits * noteRx * 1.85f
                    noteHitTargets.add(NoteHitTarget(note.event, Offset(noteX, y), radius = staffSpacing * 2.2f))
                    val color = when {
                        stepPos < activeIdx || snapshot.isComplete -> palette.noteCompleted
                        isActive && note.event.pitch in snapshot.matchedPitches -> palette.noteCorrect
                        isActive -> palette.noteExpected
                        else -> palette.ink
                    }

                    val shape = NoteDurationClassifier.classify(note.event.durationTicks, tpq)

                    // Ledger lines
                    val ledgers = NotationMapper.ledgerLinePositions(drawDiatonic, note.clef)
                    for (lPos in ledgers) {
                        val ly = yForDiatonic(lPos, note.clef)
                        drawLine(
                            color = if (isActive) color else palette.staffLine,
                            start = Offset(noteX - noteRx * 1.55f, ly),
                            end = Offset(noteX + noteRx * 1.55f, ly),
                            strokeWidth = 1.9f,
                        )
                    }

                    // Accidental (Bravura SMuFL sharp / flat / natural)
                    if (note.spelled.showAccidental) {
                        accidentalPaint.textSize = if (hasBravura) staffSpacing * 3.7f else staffSpacing * 1.7f
                        accidentalPaint.color = color.toArgb()
                        val sym = when {
                            note.spelled.accidental > 0 -> sharpGlyph
                            note.spelled.accidental < 0 -> flatGlyph
                            else -> naturalGlyph
                        }
                        val ayOff = if (hasBravura) 0f else staffSpacing * 0.5f
                        val accX = minOf(x, noteX) - noteRx * 1.95f
                        drawContext.canvas.nativeCanvas.drawText(sym, accX, y + ayOff, accidentalPaint)
                    }

                    drawNotehead(
                        center = Offset(noteX, y),
                        rx = if (shape.isHollow) noteRx * 1.08f else noteRx,
                        ry = noteRy,
                        color = color,
                        hollowFill = palette.background,
                        hollow = shape.isHollow,
                        tilted = shape.hasStem,
                    )

                    if (shape.dotted) {
                        val dotX = maxOf(x, noteX) + noteRx * 1.75f
                        drawCircle(
                            color = color,
                            radius = (staffSpacing * 0.16f).coerceAtLeast(2.5f),
                            center = Offset(dotX, y - staffSpacing * 0.15f),
                        )
                    }

                    val stemUp = if (hasMultiVoiceByClef[note.clef] == true) {
                        note.event.voice == 1
                    } else {
                        stemUpByClef[note.clef] ?: (drawDiatonic < (if (note.clef == StaffClef.TREBLE) NotationMapper.TREBLE_BOTTOM_LINE + 4 else NotationMapper.BASS_BOTTOM_LINE + 4))
                    }

                    if (note.event.tieStart || note.event.slurStart || note.event.slurEnd) {
                        systemCurves.add(
                            CurveAnchor(
                                clef = note.clef,
                                pitch = note.event.pitch,
                                x = noteX,
                                y = y,
                                above = !stemUp,
                                tieStart = note.event.tieStart,
                                slurStart = note.event.slurStart,
                                slurEnd = note.event.slurEnd,
                            ),
                        )
                    }

                    if (shape.hasStem) {
                        val stemX = if (stemUp) x + noteRx - 1.2f else x - noteRx + 1.2f
                        val isShort = shape.duration == NoteVisualDuration.EIGHTH || shape.duration == NoteVisualDuration.SIXTEENTH
                        if (isShort) {
                            val anchor = StemAnchor(stepPos, note.clef, x, stemX, y, stemUp, beatBucket, shape.duration, color, shape.triplet)
                            shortNotesByClef.getOrPut(note.clef) { mutableListOf() }.add(anchor)
                        } else {
                            val stemEndY = if (stemUp) y - stemHeight else y + stemHeight
                            drawLine(color = color, start = Offset(stemX, y), end = Offset(stemX, stemEndY), strokeWidth = 2.3f)
                        }
                    }
                }

                // For beaming, record the outermost anchor per clef on this step.
                for ((_, list) in shortNotesByClef) {
                    val primary = if (list.first().stemUp) list.minBy { it.noteY } else list.maxBy { it.noteY }
                    beamAnchors.add(primary)
                    // Draw vertical connectors between chord notes on same short step.
                    if (list.size > 1) {
                        val topY = list.minOf { it.noteY }
                        val botY = list.maxOf { it.noteY }
                        drawLine(primary.color, Offset(primary.stemX, topY), Offset(primary.stemX, botY), strokeWidth = 2.3f)
                    }
                }

                // Articulations (staccato dot, accent >, fermata) per clef on this step.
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
                    // Articulations sit on the notehead side (below when stemUp, above when stemDown).
                    val artBelow = clefStemUp
                    var artY = if (artBelow) ys.max() + staffSpacing * 0.95f else ys.min() - staffSpacing * 0.95f
                    val artColor = when {
                        stepPos < activeIdx || snapshot.isComplete -> palette.noteCompleted
                        isActive -> palette.noteExpected
                        else -> palette.ink
                    }

                    if (hasStacc) {
                        drawCircle(
                            color = artColor,
                            radius = (staffSpacing * 0.17f).coerceAtLeast(2.4f),
                            center = Offset(x, artY),
                        )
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

                // Fingering numbers (1–5)
                val trebleFingerings = step.notes
                    .filter { it.clef == StaffClef.TREBLE && it.event.fingering != null }
                    .sortedByDescending { it.event.pitch }
                val bassFingerings = step.notes
                    .filter { it.clef == StaffClef.BASS && it.event.fingering != null }
                    .sortedBy { it.event.pitch }

                fingeringPaint.textSize = (staffSpacing * 1.15f).coerceIn(14f, 21f)
                fingeringPaint.color = when {
                    isActive -> palette.noteExpected.toArgb()
                    stepPos < activeIdx || snapshot.isComplete -> palette.noteCompleted.toArgb()
                    else -> palette.fingeringDefault.toArgb()
                }

                val trebleTopNoteY = trebleFingerings.firstOrNull()
                    ?.let { yForDiatonic(it.spelled.diatonicIndex + trebleShift, StaffClef.TREBLE) }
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
                    ?.let { yForDiatonic(it.spelled.diatonicIndex + bassShift, StaffClef.BASS) }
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

                // Wrong pressed keys as red ghost noteheads on the current step column
                if (isActive && snapshot.wrongPitches.isNotEmpty()) {
                    for (wrongPitch in snapshot.wrongPitches) {
                        val wrongClef = if (wrongPitch < 60) StaffClef.BASS else StaffClef.TREBLE
                        val spelled = NotationMapper.spellPitch(wrongPitch, mKeySig.sharpsFlats)
                        val wy = yForDiatonic(spelled.diatonicIndex, wrongClef)
                        val ledgers = NotationMapper.ledgerLinePositions(spelled.diatonicIndex, wrongClef)
                        for (lPos in ledgers) {
                            val ly = yForDiatonic(lPos, wrongClef)
                            drawLine(palette.noteWrong.copy(alpha = 0.85f), Offset(x - noteRx * 1.55f, ly), Offset(x + noteRx * 1.55f, ly), strokeWidth = 1.9f)
                        }
                        drawNotehead(center = Offset(x, wy), rx = noteRx, ry = noteRy, color = palette.noteWrong, hollowFill = palette.background, hollow = false, tilted = true)
                    }
                }
            }

            // Render beams for consecutive short notes grouped by (clef, beatBucket),
            // or individual curved flags for isolated short notes.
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
                        sorted.any { it.stepIndex == activeIdx && !snapshot.isComplete } -> palette.noteExpected
                        sorted.all { it.stepIndex < activeIdx || snapshot.isComplete } -> palette.noteCompleted
                        else -> palette.ink
                    }

                    fun beamYAt(px: Float): Float = beamYStart + (px - first.x) * slope

                    for (a in sorted) {
                        val endY = beamYAt(a.stemX)
                        drawLine(a.color, Offset(a.stemX, a.noteY), Offset(a.stemX, endY), strokeWidth = 2.3f)
                    }
                    // Primary beam
                    drawLine(beamColor, Offset(first.stemX, beamYAt(first.stemX)), Offset(last.stemX, beamYAt(last.stemX)), strokeWidth = beamThickness)

                    // Triplet numeral "3" centered outside the beam when notes are triplets.
                    if (sorted.size == 3 && sorted.any { it.triplet }) {
                        val midBeamX = (first.stemX + last.stemX) / 2f
                        val midBeamY = beamYAt(midBeamX) + if (groupUp) -staffSpacing * 0.55f else staffSpacing * 1.15f
                        labelPaint.textSize = (staffSpacing * 1.05f).coerceIn(13f, 18f)
                        val oldAlign = labelPaint.textAlign
                        labelPaint.textAlign = Paint.Align.CENTER
                        drawContext.canvas.nativeCanvas.drawText("3", midBeamX, midBeamY, labelPaint)
                        labelPaint.textAlign = oldAlign
                    }

                    // Secondary beam segments for sixteenth notes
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

        // Draw MusicXML ties (short curved tail) and slurs (phrase arcs between slurStart..slurEnd).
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

        // Draw dynamic hairpin wedges ("<" crescendo, ">" decrescendo) between the staves.
        val sysStartTick = measureStartByNum[sysMeasures.first()] ?: 0L
        val lastM = sysMeasures.last()
        val sysEndTick = (measureStartByNum[lastM] ?: sysStartTick) + (measureLenByNum[lastM] ?: (tpq.toLong() * 4L))
        val wedgeHalfH = staffSpacing * 0.46f
        val wedgeY = dynamicsY - staffSpacing * 0.25f
        for (hp in score.hairpins) {
            if (hp.endTick <= sysStartTick || hp.startTick >= sysEndTick) continue
            val sx = if (hp.startTick < sysStartTick) headerX else (tickToSystemX(hp.startTick) ?: continue)
            val ex = if (hp.endTick > sysEndTick) (headerX + sysMeasures.size * measureWidth) else (tickToSystemX(hp.endTick) ?: continue)
            if (ex - sx < 10f) continue
            if (hp.isCrescendo) {
                drawLine(palette.ink.copy(alpha = 0.85f), Offset(sx, wedgeY), Offset(ex, wedgeY - wedgeHalfH), strokeWidth = 2.0f)
                drawLine(palette.ink.copy(alpha = 0.85f), Offset(sx, wedgeY), Offset(ex, wedgeY + wedgeHalfH), strokeWidth = 2.0f)
            } else {
                drawLine(palette.ink.copy(alpha = 0.85f), Offset(sx, wedgeY - wedgeHalfH), Offset(ex, wedgeY), strokeWidth = 2.0f)
                drawLine(palette.ink.copy(alpha = 0.85f), Offset(sx, wedgeY + wedgeHalfH), Offset(ex, wedgeY), strokeWidth = 2.0f)
            }
        }

        // Draw sustain pedal markings ("Ped." / release asterisk "*") below the bass staff
        // with horizontal collision avoidance so instant re-pedals (* immediately before Ped.) never overlap.
        if (score.pedalMarkings.isNotEmpty()) {
            val sysPedals = score.pedalMarkings
                .filter { it.tick >= sysStartTick && it.tick < sysEndTick }
                .mapNotNull { pm -> tickToSystemX(pm.tick)?.let { x -> pm to x } }
            if (sysPedals.isNotEmpty()) {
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
                musicPaint.color = palette.pedal.toArgb()
                musicPaint.textSize = if (hasBravura) staffSpacing * 3.1f else staffSpacing * 1.45f
                for (i in sysPedals.indices) {
                    val glyph = if (sysPedals[i].first.isDown) pedalDownGlyph else pedalUpGlyph
                    drawContext.canvas.nativeCanvas.drawText(glyph, xs[i], pedalY, musicPaint)
                }
                musicPaint.color = palette.ink.toArgb()
            }
        }
    }
}

private fun DrawScope.drawInlineRest(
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
        val baseline = when (duration) {
            NoteVisualDuration.WHOLE -> topY + staffSpacing
            NoteVisualDuration.HALF -> topY + staffSpacing * 2.0f
            else -> topY + staffSpacing * 2.0f
        }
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

private fun Color.toArgb(): Int = android.graphics.Color.argb(
    (alpha * 255).toInt(),
    (red * 255).toInt(),
    (green * 255).toInt(),
    (blue * 255).toInt(),
)

private fun DrawScope.drawNotehead(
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
