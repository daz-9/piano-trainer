package dev.daz.pianotrainer.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.daz.pianotrainer.midi.FinishedRecording
import dev.daz.pianotrainer.midi.MidiConnectionManager
import dev.daz.pianotrainer.midi.MidiConstants
import dev.daz.pianotrainer.midi.MidiEvent
import dev.daz.pianotrainer.midi.MidiRecorder
import dev.daz.pianotrainer.midi.MidiRecordingRepository
import dev.daz.pianotrainer.midi.StoredRecording
import dev.daz.pianotrainer.score.HandAssignment
import dev.daz.pianotrainer.score.NotationMapper
import dev.daz.pianotrainer.score.PracticeCoach
import dev.daz.pianotrainer.score.PracticeEngine
import dev.daz.pianotrainer.score.PracticeHandFilter
import dev.daz.pianotrainer.score.PracticeInsightsTracker
import dev.daz.pianotrainer.score.SavedScorePrefs
import dev.daz.pianotrainer.score.Score
import dev.daz.pianotrainer.score.TempoMap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import androidx.compose.runtime.rememberCoroutineScope

@Composable
fun PracticeScreen(
    scoreId: String,
    score: Score,
    initialPrefs: SavedScorePrefs,
    onSavePrefs: (SavedScorePrefs) -> Unit,
    midiManager: MidiConnectionManager,
    onBackToLibrary: () -> Unit,
    onOpenMidiSheet: () -> Unit,
) {
    val connectedDevice by midiManager.connectedDevice.collectAsState()
    val activeNotes by midiManager.activeNotes.collectAsState()
    val sustainPedal by midiManager.sustainPedal.collectAsState()

    var trackAssignments by remember(scoreId) { mutableStateOf(initialPrefs.trackAssignments) }
    var splitPoint by remember(scoreId) { mutableStateOf(initialPrefs.splitPoint) }
    var tempoPercent by remember(scoreId) { mutableStateOf(initialPrefs.tempoPercent) }
    var showTracksSheet by remember(scoreId) { mutableStateOf(false) }
    var showInsightsSheet by remember(scoreId) { mutableStateOf(false) }
    var tempoMode by remember(scoreId) { mutableStateOf(false) }
    var isTempoPlaying by remember(scoreId) { mutableStateOf(false) }

    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()
    val recordingRepository = remember(context) { MidiRecordingRepository(context) }
    val recorder = remember { MidiRecorder() }
    var isRecording by remember { mutableStateOf(false) }
    var recordingElapsedSec by remember { mutableStateOf(0) }
    var pendingSave by remember { mutableStateOf<Pair<FinishedRecording, String>?>(null) }
    var showRecordingsSheet by remember { mutableStateOf(false) }
    var recordings by remember { mutableStateOf<List<StoredRecording>>(emptyList()) }
    var recordingStatus by remember { mutableStateOf<String?>(null) }

    val insightsTracker = remember(scoreId) { PracticeInsightsTracker() }
    var insightsVersion by remember(scoreId) { mutableStateOf(0) }

    // Update live recording timer once per second while recording.
    LaunchedEffect(isRecording) {
        if (!isRecording) {
            recordingElapsedSec = 0
            return@LaunchedEffect
        }
        while (isRecording) {
            recordingElapsedSec = (recorder.elapsedMs() / 1000L).toInt()
            delay(500L)
        }
    }

    val prepared = remember(score, trackAssignments, splitPoint) {
        NotationMapper.prepare(score, handAssignments = trackAssignments, splitPoint = splitPoint)
    }
    val engine = remember(prepared) { PracticeEngine(prepared) }
    var snapshot by remember(engine) { mutableStateOf(engine.snapshot()) }
    var handFilter by remember(engine) { mutableStateOf(PracticeHandFilter.BOTH) }
    var isSelectingLoop by remember(engine) { mutableStateOf(false) }
    var pendingLoopRange by remember(engine) { mutableStateOf<IntRange?>(null) }

    val activeLoopRange: IntRange? = run {
        val s = snapshot.loopStartMeasure
        val e = snapshot.loopEndMeasure
        if (s != null && e != null && s <= e) s..e else null
    }

    fun jumpToMeasure(measureNum: Int) {
        val idx = engine.steps().indexOfFirst { it.measureNumber == measureNum }
        if (idx >= 0) engine.jumpToStep(idx)
        snapshot = engine.snapshot()
    }

    fun handleMeasureTap(tappedMeasure: Int) {
        val current = pendingLoopRange
        pendingLoopRange = when {
            current == null -> tappedMeasure..tappedMeasure
            current.first == current.last && tappedMeasure != current.first -> {
                minOf(current.first, tappedMeasure)..maxOf(current.first, tappedMeasure)
            }
            else -> tappedMeasure..tappedMeasure
        }
    }

    // Persist per-score practice preferences whenever track mapping, split point, or tempo changes.
    LaunchedEffect(scoreId, trackAssignments, splitPoint, tempoPercent) {
        onSavePrefs(
            SavedScorePrefs(
                trackAssignments = trackAssignments,
                splitPoint = splitPoint,
                tempoPercent = tempoPercent,
            ),
        )
    }

    // Subscribe to live MIDI NoteOn / NoteOff events to drive verification + practice insights.
    LaunchedEffect(engine, midiManager) {
        var stepShownAtMs = System.currentTimeMillis()
        var lastCompletedMeasure: Int? = null

        midiManager.events.collect { event ->
            recorder.record(event)
            val before = engine.snapshot()
            val after = when (event) {
                is MidiEvent.NoteOn -> engine.onNoteOn(event.note)
                is MidiEvent.NoteOff -> engine.onNoteOff(event.note)
                else -> before
            }

            if (event is MidiEvent.NoteOn) {
                val advanced = after.stepIndex != before.stepIndex || (after.isComplete && !before.isComplete)
                if (advanced) {
                    val elapsed = (System.currentTimeMillis() - stepShownAtMs).coerceAtLeast(0L)
                    insightsTracker.recordStepCompleted(
                        expectedPitches = before.expectedPitches,
                        fromMeasure = lastCompletedMeasure,
                        toMeasure = before.currentMeasure,
                        elapsedMs = elapsed,
                    )
                    lastCompletedMeasure = before.currentMeasure
                    stepShownAtMs = System.currentTimeMillis()
                    insightsVersion++
                } else if (event.note in after.wrongPitches && event.note !in before.wrongPitches) {
                    insightsTracker.recordWrongNote(
                        expectedPitches = after.expectedPitches,
                        wrongPitch = event.note,
                        fromMeasure = lastCompletedMeasure,
                        toMeasure = after.currentMeasure,
                    )
                    insightsVersion++
                }
            }

            snapshot = after
        }
    }

    // Optional tempo-guided visual playhead (scaled by tempoPercent, honoring A–B loops).
    LaunchedEffect(engine, tempoMode, isTempoPlaying, tempoPercent) {
        if (!tempoMode || !isTempoPlaying) return@LaunchedEffect
        val steps = engine.steps()
        if (steps.isEmpty()) return@LaunchedEffect
        while (tempoMode && isTempoPlaying) {
            val idx = engine.snapshot().stepIndex
            val curStep = steps.getOrNull(idx) ?: break
            val nextStep = steps.getOrNull(idx + 1)
            val baseWaitMs = if (nextStep != null) {
                val curMs = TempoMap.tickToMs(curStep.startTick, score.tempoChanges, score.ticksPerQuarter)
                val nextMs = TempoMap.tickToMs(nextStep.startTick, score.tempoChanges, score.ticksPerQuarter)
                (nextMs - curMs).coerceAtLeast(80.0)
            } else {
                500.0
            }
            val scaledDelay = (baseWaitMs * 100.0 / tempoPercent.coerceIn(25, 120)).toLong().coerceAtLeast(60L)
            delay(scaledDelay)
            if (idx < steps.lastIndex) {
                engine.jumpToStep(idx + 1)
                snapshot = engine.snapshot()
            } else if (engine.loopStartMeasure != null && engine.loopEndMeasure != null) {
                engine.jumpToStep(0)
                snapshot = engine.snapshot()
            } else {
                isTempoPlaying = false
                break
            }
        }
    }

    // Close sub-modes (Tracks / Insights / Recordings sheet / bar loop selection) on back before exiting PracticeScreen.
    BackHandler(enabled = showTracksSheet || showInsightsSheet || showRecordingsSheet || isSelectingLoop) {
        when {
            showTracksSheet -> showTracksSheet = false
            showInsightsSheet -> showInsightsSheet = false
            showRecordingsSheet -> showRecordingsSheet = false
            isSelectingLoop -> {
                isSelectingLoop = false
                pendingLoopRange = null
            }
        }
    }

    Surface(
        modifier = Modifier.fillMaxSize(),
        color = Color(0xFF0E1014),
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .safeDrawingPadding()
                .padding(horizontal = 20.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            // Top bar: Back to Library, title + measure info, MIDI status pill
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier.weight(1f),
                ) {
                    TextButton(onClick = onBackToLibrary) {
                        Text("← Scores", color = Color(0xFF8CC0FF))
                    }
                    Column {
                        Text(
                            text = score.title,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = Color(0xFFF0F2F5),
                        )
                        val progressText = if (snapshot.isComplete) {
                            "Finished — tap Reset to practice again"
                        } else {
                            "Measure ${snapshot.currentMeasure} · Step ${snapshot.stepIndex + 1} / ${snapshot.totalSteps}"
                        }
                        Text(
                            text = progressText,
                            style = MaterialTheme.typography.labelSmall,
                            color = if (snapshot.isComplete) Color(0xFF7CD49B) else Color(0xFF9AA3B2),
                        )
                    }
                }

                MidiStatusPill(
                    connectedName = connectedDevice?.let { "${it.name} · ${it.transport.name}" },
                    onClick = onOpenMidiSheet,
                )
            }

            // Compact practice controls bar (Hands L/R/Both + Measure navigation + Reset)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    for (option in PracticeHandFilter.entries) {
                        val label = when (option) {
                            PracticeHandFilter.BOTH -> "Both Hands"
                            PracticeHandFilter.RIGHT -> "Right"
                            PracticeHandFilter.LEFT -> "Left"
                        }
                        FilterChip(
                            selected = handFilter == option,
                            onClick = {
                                handFilter = option
                                engine.setHandFilter(option)
                                val loop = activeLoopRange
                                if (loop != null) {
                                    engine.setMeasureLoop(loop.first, loop.last)
                                }
                                snapshot = engine.snapshot()
                            },
                            label = { Text(label) },
                        )
                    }
                    OutlinedButton(onClick = { showTracksSheet = true }) {
                        Text("Tracks")
                    }
                    OutlinedButton(onClick = { showInsightsSheet = true }) {
                        Text("Insights")
                    }
                    FilterChip(
                        selected = isRecording,
                        onClick = {
                            if (isRecording) {
                                val finished = recorder.stop()
                                isRecording = false
                                val defaultName = MidiRecorder.defaultRecordingName(score.title)
                                pendingSave = finished to defaultName
                            } else {
                                recorder.start()
                                isRecording = true
                            }
                        },
                        label = {
                            Text(
                                if (isRecording) "● Stop ${formatDuration(recordingElapsedSec)}" else "Record",
                                color = if (isRecording) Color(0xFFFF8F8F) else Color.Unspecified,
                            )
                        },
                    )
                    OutlinedButton(onClick = {
                        recordingStatus = null
                        coroutineScope.launch {
                            recordings = withContext(Dispatchers.IO) { recordingRepository.listRecordings() }
                        }
                        showRecordingsSheet = true
                    }) {
                        Text("Takes")
                    }
                    FilterChip(
                        selected = tempoMode,
                        onClick = {
                            tempoMode = !tempoMode
                            if (!tempoMode) isTempoPlaying = false
                        },
                        label = { Text(if (tempoMode) "Tempo $tempoPercent%" else "Wait Mode") },
                    )
                }

                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (isSelectingLoop) {
                        val rangeLabel = pendingLoopRange?.let { r ->
                            if (r.first == r.last) "Bar ${r.first}" else "Bars ${r.first}–${r.last}"
                        } ?: "Tap bars on sheet"
                        Text(
                            text = rangeLabel,
                            style = MaterialTheme.typography.labelLarge,
                            color = Color(0xFFF0C35E),
                        )
                        Button(
                            onClick = {
                                val r = pendingLoopRange
                                if (r != null) {
                                    engine.setMeasureLoop(r.first, r.last)
                                    snapshot = engine.snapshot()
                                }
                                isSelectingLoop = false
                            },
                            enabled = pendingLoopRange != null,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = Color(0xFF5BD187),
                                contentColor = Color(0xFF0A1A12),
                            ),
                        ) {
                            Text("Confirm")
                        }
                        OutlinedButton(onClick = {
                            isSelectingLoop = false
                            pendingLoopRange = null
                        }) {
                            Text("Cancel")
                        }
                    } else {
                        FilterChip(
                            selected = activeLoopRange != null,
                            onClick = {
                                // Start bar-selection mode pre-highlighted with active loop or current bar.
                                pendingLoopRange = activeLoopRange ?: (snapshot.currentMeasure..snapshot.currentMeasure)
                                isSelectingLoop = true
                            },
                            label = {
                                Text(
                                    activeLoopRange?.let { r ->
                                        if (r.first == r.last) "Loop: Bar ${r.first}" else "Loop: ${r.first}–${r.last}"
                                    } ?: "Repeat Bars",
                                )
                            },
                        )
                        if (activeLoopRange != null) {
                            TextButton(onClick = {
                                val currentBar = snapshot.currentMeasure
                                engine.setMeasureLoop(null, null)
                                pendingLoopRange = null
                                jumpToMeasure(currentBar)
                            }) {
                                Text("Clear", color = Color(0xFFE09F9F))
                            }
                        }
                        OutlinedButton(onClick = {
                            engine.previousMeasure()
                            snapshot = engine.snapshot()
                        }) {
                            Text("Prev Bar")
                        }
                        OutlinedButton(onClick = {
                            engine.nextMeasure()
                            snapshot = engine.snapshot()
                        }) {
                            Text("Next Bar")
                        }
                        OutlinedButton(onClick = {
                            engine.reset()
                            snapshot = engine.snapshot()
                        }) {
                            Text("Reset")
                        }
                    }
                }
            }

            // Optional compact tempo-guided playback bar
            if (tempoMode) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(Color(0xFF161A22))
                        .padding(horizontal = 14.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Button(
                        onClick = { isTempoPlaying = !isTempoPlaying },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = Color(0xFF5BA4FC),
                            contentColor = Color(0xFF07111C),
                        ),
                    ) {
                        Text(if (isTempoPlaying) "Pause" else "Play")
                    }
                    Text(
                        text = "Speed: $tempoPercent% (${(score.initialBpm * tempoPercent / 100.0).toInt()} BPM)",
                        style = MaterialTheme.typography.labelLarge,
                        color = Color(0xFFD6DAE2),
                    )
                    Slider(
                        value = tempoPercent.toFloat(),
                        onValueChange = { tempoPercent = ((it.toInt() / 5) * 5).coerceIn(25, 120) },
                        valueRange = 25f..120f,
                        modifier = Modifier.weight(1f),
                    )
                }
            }

            // Grand-staff sheet music stage (keep full stationary page even when repeating one bar)
            val displaySteps = engine.allHandSteps()
            val activeTick = engine.steps().getOrNull(snapshot.stepIndex)?.startTick
            val displayIdx = activeTick?.let { tick -> displaySteps.indexOfFirst { it.startTick == tick } }
                ?.takeIf { it >= 0 }
                ?: 0
            SheetMusicView(
                prepared = prepared,
                steps = displaySteps,
                snapshot = snapshot.copy(stepIndex = displayIdx),
                isSelectingLoop = isSelectingLoop,
                pendingLoopRange = pendingLoopRange,
                activeLoopRange = activeLoopRange,
                onMeasureTapped = ::handleMeasureTap,
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .clip(RoundedCornerShape(14.dp))
                    .border(
                        width = if (isSelectingLoop) 2.dp else 1.dp,
                        color = if (isSelectingLoop) Color(0xFFC98A00) else Color(0xFFD6D1C7),
                        shape = RoundedCornerShape(14.dp),
                    ),
            )

            // Honest, calm feedback readout strip
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 4.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                val expectedText = if (snapshot.expectedPitches.isEmpty()) {
                    "Complete"
                } else {
                    "Expected: " + snapshot.expectedPitches.sorted().joinToString(" ") { MidiConstants.noteName(it) }
                }
                val wrongText = if (snapshot.wrongPitches.isEmpty()) {
                    ""
                } else {
                    "   ·   Wrong: " + snapshot.wrongPitches.sorted().joinToString(" ") { MidiConstants.noteName(it) }
                }
                Row(modifier = Modifier.weight(1f)) {
                    Text(
                        text = expectedText,
                        style = MaterialTheme.typography.bodyMedium,
                        fontFamily = FontFamily.Monospace,
                        color = Color(0xFF8CC0FF),
                    )
                    if (wrongText.isNotEmpty()) {
                        Text(
                            text = wrongText,
                            style = MaterialTheme.typography.bodyMedium,
                            fontFamily = FontFamily.Monospace,
                            color = Color(0xFFE86C6C),
                        )
                    }
                }

                Spacer(modifier = Modifier.width(16.dp))
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Text(
                        text = "Sustain $sustainPedal",
                        style = MaterialTheme.typography.labelMedium,
                        color = Color(0xFF9AA3B2),
                    )
                    LinearProgressIndicator(
                        progress = { sustainPedal / 127f },
                        modifier = Modifier
                            .width(110.dp)
                            .height(6.dp)
                            .clip(RoundedCornerShape(3.dp)),
                        color = Color(0xFF5BA4FC),
                        trackColor = Color(0xFF2A303C),
                    )
                }
            }

            // Anchored 88-key visualizer showing expected (blue), correct (green), and wrong (red)
            PianoKeyboardView(
                activeNotes = activeNotes,
                expectedNotes = snapshot.expectedPitches,
                wrongNotes = snapshot.wrongPitches,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(140.dp)
                    .clip(RoundedCornerShape(10.dp)),
            )
        }
    }

    if (showTracksSheet) {
        TrackAssignmentSheet(
            score = score,
            assignments = trackAssignments,
            splitPoint = splitPoint,
            onAssign = { trackIdx, hand ->
                trackAssignments = trackAssignments + (trackIdx to hand)
            },
            onSplitPointChange = { newSplit ->
                splitPoint = newSplit
            },
            onDismiss = { showTracksSheet = false },
        )
    }

    if (showInsightsSheet) {
        val summary = remember(insightsVersion) { insightsTracker.summary() }
        val coachReport = remember(summary, score) {
            PracticeCoach.analyze(summary, score.initialKeySignature)
        }
        TroubleSpotsSheet(
            summary = summary,
            coachReport = coachReport,
            onApplyPrescription = { rx ->
                handFilter = rx.suggestedHand
                engine.setHandFilter(rx.suggestedHand)
                engine.setMeasureLoop(rx.loopRange.first, rx.loopRange.last)
                tempoPercent = rx.suggestedTempoPercent
                tempoMode = true
                isTempoPlaying = false
                snapshot = engine.snapshot()
                showInsightsSheet = false
            },
            onLoopRange = { range ->
                engine.setMeasureLoop(range.first, range.last)
                snapshot = engine.snapshot()
                showInsightsSheet = false
            },
            onClearStats = {
                insightsTracker.clear()
                insightsVersion++
            },
            onDismiss = { showInsightsSheet = false },
        )
    }

    pendingSave?.let { (finished, defaultName) ->
        SaveRecordingDialog(
            defaultName = defaultName,
            noteCount = finished.noteCount,
            durationSec = (finished.durationMs / 1000L).toInt(),
            onSave = { customName ->
                pendingSave = null
                coroutineScope.launch {
                    val saved = withContext(Dispatchers.IO) {
                        recordingRepository.saveRecording(finished, customName, score.title)
                    }
                    recordingStatus = "Saved ${saved.fileName}"
                    recordings = withContext(Dispatchers.IO) { recordingRepository.listRecordings() }
                }
            },
            onDiscard = { pendingSave = null },
        )
    }

    if (showRecordingsSheet) {
        RecordingsSheet(
            recordings = recordings,
            statusMessage = recordingStatus,
            onExport = { rec, destUri ->
                coroutineScope.launch {
                    val res = withContext(Dispatchers.IO) { recordingRepository.exportToUri(rec.id, destUri) }
                    recordingStatus = if (res.isSuccess) "Exported ${rec.fileName}" else "Export failed"
                }
            },
            onDelete = { rec ->
                coroutineScope.launch {
                    withContext(Dispatchers.IO) { recordingRepository.deleteRecording(rec.id) }
                    recordings = withContext(Dispatchers.IO) { recordingRepository.listRecordings() }
                    recordingStatus = "Deleted ${rec.fileName}"
                }
            },
            onDismiss = { showRecordingsSheet = false },
        )
    }
}
