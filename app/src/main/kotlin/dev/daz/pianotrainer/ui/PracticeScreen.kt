package dev.daz.pianotrainer.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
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
import dev.daz.pianotrainer.audio.PianoVoice
import dev.daz.pianotrainer.audio.SimplePianoSynth
import dev.daz.pianotrainer.midi.FinishedRecording
import dev.daz.pianotrainer.midi.MidiConnectionManager
import dev.daz.pianotrainer.midi.MidiConstants
import dev.daz.pianotrainer.midi.MidiEvent
import dev.daz.pianotrainer.midi.MidiRecorder
import dev.daz.pianotrainer.midi.MidiRecordingRepository
import dev.daz.pianotrainer.midi.StoredRecording
import dev.daz.pianotrainer.score.AutoFingering
import dev.daz.pianotrainer.score.HandAssignment
import dev.daz.pianotrainer.score.NotationMapper
import dev.daz.pianotrainer.score.PracticeCoach
import dev.daz.pianotrainer.score.PracticeEngine
import dev.daz.pianotrainer.score.PracticeHandFilter
import dev.daz.pianotrainer.score.PracticeHistoryRepository
import dev.daz.pianotrainer.score.PracticeInsightsTracker
import dev.daz.pianotrainer.score.RhythmSummary
import dev.daz.pianotrainer.score.RhythmTracker
import dev.daz.pianotrainer.score.SavedScorePrefs
import dev.daz.pianotrainer.score.Score
import dev.daz.pianotrainer.score.ScorePrefsRepository
import dev.daz.pianotrainer.score.TempoMap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import androidx.compose.runtime.rememberCoroutineScope

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PracticeScreen(
    scoreId: String,
    score: Score,
    initialPrefs: SavedScorePrefs,
    onSavePrefs: (SavedScorePrefs) -> Unit,
    onRenameScore: (String) -> Unit = {},
    midiManager: MidiConnectionManager,
    onBackToLibrary: () -> Unit,
    onOpenMidiSheet: () -> Unit,
) {
    val connectedDevice by midiManager.connectedDevice.collectAsState()
    val canSendMidi by midiManager.canSendMidi.collectAsState()
    val activeNotes by midiManager.activeNotes.collectAsState()
    val sustainPedal by midiManager.sustainPedal.collectAsState()

    var trackAssignments by remember(scoreId) { mutableStateOf(initialPrefs.trackAssignments) }
    var splitPoint by remember(scoreId) { mutableStateOf(initialPrefs.splitPoint) }
    var tempoPercent by remember(scoreId) { mutableStateOf(initialPrefs.tempoPercent) }
    var showTracksSheet by remember(scoreId) { mutableStateOf(false) }
    var showInsightsSheet by remember(scoreId) { mutableStateOf(false) }
    var showToolsSheet by remember(scoreId) { mutableStateOf(false) }
    var tempoMode by remember(scoreId) { mutableStateOf(false) }
    var isTempoPlaying by remember(scoreId) { mutableStateOf(false) }
    var synthAudioEnabled by remember(scoreId) { mutableStateOf(false) }
    var sendToPiano by remember(scoreId) { mutableStateOf(false) }
    var metronomeClickEnabled by remember(scoreId) { mutableStateOf(false) }
    var showRenameDialog by remember(scoreId) { mutableStateOf(false) }
    val rhythmTracker = remember(scoreId) { RhythmTracker() }
    var rhythmSummary by remember(scoreId) { mutableStateOf(RhythmSummary()) }
    var expectedStepAtMs by remember(scoreId) { mutableStateOf(0L) }

    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()
    val recordingRepository = remember(context) { MidiRecordingRepository(context) }
    val historyRepository = remember(context) { PracticeHistoryRepository(context) }
    val globalPrefs = remember(context) { ScorePrefsRepository(context) }
    var pianoVoice by remember {
        mutableStateOf(
            runCatching { PianoVoice.valueOf(globalPrefs.loadPianoVoice()) }.getOrDefault(PianoVoice.GRAND),
        )
    }
    val synth = remember { SimplePianoSynth(initialVoice = pianoVoice) }
    LaunchedEffect(pianoVoice) {
        synth.voice = pianoVoice
    }
    DisposableEffect(Unit) {
        onDispose { synth.release() }
    }
    var simpleMode by remember { mutableStateOf(globalPrefs.loadSimpleMode()) }
    var autoFingering by remember(scoreId) { mutableStateOf(false) }
    var fingeringOverrides by remember(scoreId) { mutableStateOf(globalPrefs.loadFingeringOverrides(scoreId)) }
    var editingFingeringNote by remember(scoreId) { mutableStateOf<dev.daz.pianotrainer.score.NoteEvent?>(null) }
    var beatPulseOn by remember { mutableStateOf(false) }
    val recorder = remember { MidiRecorder() }
    var isRecording by remember { mutableStateOf(false) }
    var recordingElapsedSec by remember { mutableStateOf(0) }
    var pendingSave by remember { mutableStateOf<Pair<FinishedRecording, String>?>(null) }
    var showRecordingsSheet by remember { mutableStateOf(false) }
    var recordings by remember { mutableStateOf<List<StoredRecording>>(emptyList()) }
    var recordingStatus by remember { mutableStateOf<String?>(null) }

    val insightsTracker = remember(scoreId, historyRepository) { historyRepository.loadTracker(scoreId) }
    var insightsVersion by remember(scoreId) { mutableStateOf(0) }

    // Quiet visual metronome pulse (+ optional click sound) synchronized to the active Tempo Mode BPM.
    LaunchedEffect(tempoMode, isTempoPlaying, tempoPercent, score.initialBpm, metronomeClickEnabled) {
        if (!tempoMode || !isTempoPlaying) {
            beatPulseOn = false
            return@LaunchedEffect
        }
        val effectiveBpm = (score.initialBpm * tempoPercent / 100.0).coerceIn(20.0, 260.0)
        val beatMs = (60_000.0 / effectiveBpm).toLong().coerceAtLeast(200L)
        val beatsPerBar = score.initialTimeSignature.numerator.coerceAtLeast(1)
        var beatIndex = 0
        while (tempoMode && isTempoPlaying) {
            if (metronomeClickEnabled) {
                synth.playClick(accent = (beatIndex % beatsPerBar == 0))
            }
            beatIndex++
            beatPulseOn = true
            delay(110L)
            beatPulseOn = false
            delay((beatMs - 110L).coerceAtLeast(80L))
        }
    }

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
    val autoFingeringOverlay = remember(score, autoFingering) {
        if (autoFingering) AutoFingering.overlayFor(score) else emptyMap()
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
        if (!isSelectingLoop) {
            // Outside Repeat mode, tapping any bar jumps directly there.
            jumpToMeasure(tappedMeasure)
            return
        }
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
                if (tempoMode && isTempoPlaying && expectedStepAtMs > 0L && event.note in before.expectedPitches) {
                    if (rhythmTracker.recordHit(System.currentTimeMillis(), expectedStepAtMs)) {
                        rhythmSummary = rhythmTracker.summary()
                    }
                }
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
                    coroutineScope.launch(Dispatchers.IO) {
                        historyRepository.saveTracker(scoreId, insightsTracker)
                    }
                } else if (event.note in after.wrongPitches && event.note !in before.wrongPitches) {
                    insightsTracker.recordWrongNote(
                        expectedPitches = after.expectedPitches,
                        wrongPitch = event.note,
                        fromMeasure = lastCompletedMeasure,
                        toMeasure = after.currentMeasure,
                    )
                    insightsVersion++
                    coroutineScope.launch(Dispatchers.IO) {
                        historyRepository.saveTracker(scoreId, insightsTracker)
                    }
                }
            }

            snapshot = after
        }
    }

    // Optional tempo-guided visual + audio playhead (scaled by tempoPercent, honoring A–B loops).
    LaunchedEffect(engine, tempoMode, isTempoPlaying, tempoPercent, synthAudioEnabled, sendToPiano, canSendMidi) {
        if (!tempoMode || !isTempoPlaying) {
            synth.allNotesOff()
            if (canSendMidi) midiManager.sendAllNotesOff()
            return@LaunchedEffect
        }
        val steps = engine.steps()
        if (steps.isEmpty()) return@LaunchedEffect
        rhythmTracker.reset()
        rhythmSummary = RhythmSummary()
        val usePianoOut = synthAudioEnabled && sendToPiano && canSendMidi
        val useTabletSynth = synthAudioEnabled && !usePianoOut
        if (useTabletSynth) synth.start()
        var soundingPitches = emptySet<Int>()
        try {
            while (tempoMode && isTempoPlaying) {
                val idx = engine.snapshot().stepIndex
                val curStep = steps.getOrNull(idx) ?: break
                val nextStep = steps.getOrNull(idx + 1)
                expectedStepAtMs = System.currentTimeMillis()
                if (synthAudioEnabled) {
                    if (usePianoOut) {
                        for (p in soundingPitches) midiManager.sendNoteOff(p)
                        for (n in curStep.notes) midiManager.sendNoteOn(n.event.pitch, n.event.velocity)
                    } else {
                        for (p in soundingPitches) synth.noteOff(p)
                        for (n in curStep.notes) synth.noteOn(n.event.pitch, n.event.velocity)
                    }
                    soundingPitches = curStep.pitches
                }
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
        } finally {
            synth.allNotesOff()
            if (usePianoOut) midiManager.sendAllNotesOff()
        }
    }

    // Close sub-modes (Tools / Tracks / Insights / Recordings sheet / bar loop selection) on back before exiting PracticeScreen.
    BackHandler(enabled = showToolsSheet || showTracksSheet || showInsightsSheet || showRecordingsSheet || isSelectingLoop) {
        when {
            showToolsSheet -> showToolsSheet = false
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
        color = MaterialTheme.colorScheme.background,
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .safeDrawingPadding()
                .padding(horizontal = 20.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            // Clean, minimal top bar: Back, title/position, essential actions + MIDI status pill
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.weight(1f),
                ) {
                    TextButton(onClick = onBackToLibrary) {
                        Text("← Scores", color = MaterialTheme.colorScheme.primary)
                    }
                    Column(
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .clickable { showRenameDialog = true }
                            .padding(horizontal = 6.dp, vertical = 2.dp),
                    ) {
                        Text(
                            text = "${score.title} ✎",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onBackground,
                            maxLines = 1,
                        )
                        val handSuffix = when (handFilter) {
                            PracticeHandFilter.BOTH -> ""
                            PracticeHandFilter.RIGHT -> " · Right"
                            PracticeHandFilter.LEFT -> " · Left"
                        }
                        val progressText = if (snapshot.isComplete) {
                            "Finished"
                        } else {
                            "Bar ${snapshot.currentMeasure} · ${snapshot.stepIndex + 1}/${snapshot.totalSteps}$handSuffix"
                        }
                        Text(
                            text = progressText,
                            style = MaterialTheme.typography.labelSmall,
                            color = if (snapshot.isComplete) Color(0xFF7CD49B) else MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }

                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (isSelectingLoop) {
                        val rangeLabel = pendingLoopRange?.let { r ->
                            if (r.first == r.last) "Bar ${r.first}" else "Bars ${r.first}–${r.last}"
                        } ?: "Tap bars"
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
                        OutlinedButton(onClick = {
                            engine.previousMeasure()
                            snapshot = engine.snapshot()
                        }) {
                            Text("◀")
                        }
                        FilterChip(
                            selected = activeLoopRange != null,
                            onClick = {
                                pendingLoopRange = activeLoopRange ?: (snapshot.currentMeasure..snapshot.currentMeasure)
                                isSelectingLoop = true
                            },
                            label = {
                                Text(
                                    activeLoopRange?.let { r ->
                                        if (r.first == r.last) "Loop ${r.first}" else "Loop ${r.first}–${r.last}"
                                    } ?: "Repeat",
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
                                Text("×", color = Color(0xFFE09F9F))
                            }
                        }
                        OutlinedButton(onClick = {
                            engine.nextMeasure()
                            snapshot = engine.snapshot()
                        }) {
                            Text("▶")
                        }
                        FilterChip(
                            selected = isTempoPlaying,
                            onClick = {
                                if (isTempoPlaying) {
                                    isTempoPlaying = false
                                } else {
                                    tempoMode = true
                                    synthAudioEnabled = true
                                    isTempoPlaying = true
                                }
                            },
                            label = {
                                Text(
                                    if (isTempoPlaying) "■ Stop" else "Play",
                                    color = if (isTempoPlaying) Color(0xFFFF8F8F) else Color(0xFF7CD49B),
                                )
                            },
                        )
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
                                    if (isRecording) "● ${formatDuration(recordingElapsedSec)}" else "● Rec",
                                    color = if (isRecording) Color(0xFFFF8F8F) else Color(0xFFD6DAE2),
                                )
                            },
                        )
                        OutlinedButton(onClick = { showToolsSheet = true }) {
                            Text("Tools")
                        }
                        MidiStatusPill(
                            connectedName = connectedDevice?.let { "${it.name} · ${it.transport.name}" },
                            onClick = onOpenMidiSheet,
                        )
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
                    FilterChip(
                        selected = synthAudioEnabled,
                        onClick = { synthAudioEnabled = !synthAudioEnabled },
                        label = { Text(if (synthAudioEnabled) "Sound On" else "Sound Off") },
                    )
                    if (synthAudioEnabled && !(sendToPiano && canSendMidi)) {
                        FilterChip(
                            selected = pianoVoice == PianoVoice.GRAND,
                            onClick = {
                                val next = if (pianoVoice == PianoVoice.GRAND) PianoVoice.FELT else PianoVoice.GRAND
                                pianoVoice = next
                                globalPrefs.savePianoVoice(next.name)
                            },
                            label = { Text(if (pianoVoice == PianoVoice.GRAND) "Grand" else "Felt") },
                        )
                    }
                    FilterChip(
                        selected = metronomeClickEnabled,
                        onClick = { metronomeClickEnabled = !metronomeClickEnabled },
                        label = { Text("Click") },
                    )
                    if (synthAudioEnabled && canSendMidi) {
                        FilterChip(
                            selected = sendToPiano,
                            onClick = { sendToPiano = !sendToPiano },
                            label = { Text(if (sendToPiano) "Out: FP-10" else "Out: Tablet") },
                        )
                    }
                    // Quiet visual metronome beat pulse
                    Box(
                        modifier = Modifier
                            .size(12.dp)
                            .clip(CircleShape)
                            .background(if (beatPulseOn) Color(0xFF5BD187) else Color(0xFF2B3240)),
                    )
                    Text(
                        text = "Speed: $tempoPercent% (${(score.initialBpm * tempoPercent / 100.0).toInt()} BPM)",
                        style = MaterialTheme.typography.labelLarge,
                        color = Color(0xFFD6DAE2),
                    )
                    if (rhythmSummary.sampleCount > 0) {
                        Text(
                            text = rhythmSummary.formatCompact(),
                            style = MaterialTheme.typography.labelSmall,
                            fontFamily = FontFamily.Monospace,
                            color = Color(0xFF8CC0FF),
                        )
                    }
                    val tempoSliderState = remember {
                        SliderState(
                            value = tempoPercent.toFloat(),
                            trackRange = 25f..120f,
                        )
                    }
                    LaunchedEffect(tempoPercent) {
                        val target = tempoPercent.toFloat()
                        if (tempoSliderState.value != target) {
                            tempoSliderState.value = target
                        }
                    }
                    Slider(
                        state = tempoSliderState,
                        onValueChange = {
                            tempoSliderState.value = it
                            tempoPercent = ((it.toInt() / 5) * 5).coerceIn(25, 120)
                        },
                        modifier = Modifier.weight(1f),
                    )
                }
            }

            // Grand-staff sheet music stage (keep full stationary page even when repeating one bar)
            val displaySteps = remember(engine, handFilter, autoFingeringOverlay, fingeringOverrides) {
                val base = engine.allHandSteps()
                if (autoFingeringOverlay.isEmpty() && fingeringOverrides.isEmpty()) {
                    base
                } else {
                    base.map { step ->
                        step.copy(
                            notes = step.notes.map { sn ->
                                val overrideKey = "${sn.event.trackIndex}:${sn.event.startTick}:${sn.event.pitch}"
                                val overrideF = fingeringOverrides[overrideKey]
                                if (overrideF != null) {
                                    sn.copy(event = sn.event.copy(fingering = overrideF))
                                } else if (sn.event.fingering != null) {
                                    sn
                                } else {
                                    val f = autoFingeringOverlay[
                                        Triple(sn.event.trackIndex, sn.event.startTick, sn.event.pitch),
                                    ]
                                    if (f != null) sn.copy(event = sn.event.copy(fingering = f)) else sn
                                }
                            },
                        )
                    }
                }
            }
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
                onNoteLongPressed = { noteEvent -> editingFingeringNote = noteEvent },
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

            // Bottom readout + 88-key visualizer (hidden completely in Simple Mode)
            if (!simpleMode) {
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
    }

    if (showToolsSheet) {
        PracticeToolsSheet(
            handFilter = handFilter,
            tempoMode = tempoMode,
            tempoPercent = tempoPercent,
            simpleMode = simpleMode,
            autoFingering = autoFingering,
            onHandFilterChange = { option ->
                handFilter = option
                engine.setHandFilter(option)
                val loop = activeLoopRange
                if (loop != null) {
                    engine.setMeasureLoop(loop.first, loop.last)
                }
                snapshot = engine.snapshot()
            },
            onToggleTempoMode = {
                tempoMode = !tempoMode
                if (!tempoMode) isTempoPlaying = false
            },
            onToggleSimpleMode = {
                val next = !simpleMode
                simpleMode = next
                globalPrefs.saveSimpleMode(next)
            },
            onToggleAutoFingering = {
                autoFingering = !autoFingering
            },
            onOpenTracks = { showTracksSheet = true },
            onOpenInsights = { showInsightsSheet = true },
            onOpenTakes = {
                recordingStatus = null
                coroutineScope.launch {
                    recordings = withContext(Dispatchers.IO) { recordingRepository.listRecordings() }
                }
                showRecordingsSheet = true
            },
            onReset = {
                engine.reset()
                snapshot = engine.snapshot()
            },
            onDismiss = { showToolsSheet = false },
        )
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
                coroutineScope.launch(Dispatchers.IO) {
                    historyRepository.saveTracker(scoreId, insightsTracker)
                }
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
            onLoadBytes = { rec -> recordingRepository.loadRecordingBytes(rec.id) },
            canSendToPiano = canSendMidi,
            onSendNoteOn = { pitch, vel -> midiManager.sendNoteOn(pitch, vel) },
            onSendNoteOff = { pitch -> midiManager.sendNoteOff(pitch) },
            onSendAllNotesOff = { midiManager.sendAllNotesOff() },
            initialVoice = pianoVoice,
            onVoiceChange = { next ->
                pianoVoice = next
                globalPrefs.savePianoVoice(next.name)
            },
            onRename = { rec, newName ->
                coroutineScope.launch {
                    val res = withContext(Dispatchers.IO) { recordingRepository.renameRecording(rec.id, newName) }
                    recordings = withContext(Dispatchers.IO) { recordingRepository.listRecordings() }
                    recordingStatus = if (res.isSuccess) {
                        "Renamed to ${res.getOrNull()?.fileName}"
                    } else {
                        "Rename failed: ${res.exceptionOrNull()?.message}"
                    }
                }
            },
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

    editingFingeringNote?.let { note ->
        val overrideKey = "${note.trackIndex}:${note.startTick}:${note.pitch}"
        val currentOverride = fingeringOverrides[overrideKey] ?: note.fingering
        AlertDialog(
            onDismissRequest = { editingFingeringNote = null },
            containerColor = Color(0xFF1A1F28),
            titleContentColor = Color(0xFFF3F5F8),
            textContentColor = Color(0xFFD6DAE2),
            title = { Text("Edit Fingering · ${MidiConstants.noteName(note.pitch)}") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(
                        text = "Tip: Long-press any note on the sheet to set or clear its finger number.",
                        style = MaterialTheme.typography.bodySmall,
                        color = Color(0xFF9AA3B2),
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        for (f in 1..5) {
                            FilterChip(
                                selected = currentOverride == f,
                                onClick = {
                                    val updated = fingeringOverrides + (overrideKey to f)
                                    fingeringOverrides = updated
                                    globalPrefs.saveFingeringOverrides(scoreId, updated)
                                    editingFingeringNote = null
                                },
                                label = { Text(f.toString(), fontWeight = FontWeight.Bold) },
                            )
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        val updated = fingeringOverrides - overrideKey
                        fingeringOverrides = updated
                        globalPrefs.saveFingeringOverrides(scoreId, updated)
                        editingFingeringNote = null
                    },
                ) {
                    Text("Clear", color = Color(0xFFE08C8C))
                }
            },
            dismissButton = {
                TextButton(onClick = { editingFingeringNote = null }) {
                    Text("Cancel")
                }
            },
        )
    }

    if (showRenameDialog) {
        var editedTitle by remember(scoreId, score.title) { mutableStateOf(score.title) }
        val trimmed = editedTitle.trim()
        AlertDialog(
            onDismissRequest = { showRenameDialog = false },
            containerColor = Color(0xFF1A1F28),
            titleContentColor = Color(0xFFF3F5F8),
            textContentColor = Color(0xFFD6DAE2),
            title = { Text("Rename Score") },
            text = {
                OutlinedTextField(
                    value = editedTitle,
                    onValueChange = { editedTitle = it },
                    label = { Text("Title") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        onRenameScore(trimmed)
                        showRenameDialog = false
                    },
                    enabled = trimmed.isNotEmpty() && trimmed != score.title,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = Color(0xFF5BA4FC),
                        contentColor = Color(0xFF07111C),
                    ),
                ) {
                    Text("Save")
                }
            },
            dismissButton = {
                TextButton(onClick = { showRenameDialog = false }) {
                    Text("Cancel")
                }
            },
        )
    }
}
