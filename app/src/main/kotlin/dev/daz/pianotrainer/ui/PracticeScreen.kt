package dev.daz.pianotrainer.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import dev.daz.pianotrainer.audio.PianoVoice
import dev.daz.pianotrainer.audio.SimplePianoSynth
import dev.daz.pianotrainer.midi.FinishedRecording
import dev.daz.pianotrainer.midi.MidiConnectionManager
import dev.daz.pianotrainer.midi.MidiEvent
import dev.daz.pianotrainer.midi.MidiRecorder
import dev.daz.pianotrainer.midi.MidiRecordingRepository
import dev.daz.pianotrainer.midi.StoredRecording
import dev.daz.pianotrainer.score.AutoFingering
import dev.daz.pianotrainer.score.DurationSummary
import dev.daz.pianotrainer.score.DurationTracker
import dev.daz.pianotrainer.score.NotationMapper
import dev.daz.pianotrainer.score.NoteEvent
import dev.daz.pianotrainer.score.PracticeCoach
import dev.daz.pianotrainer.score.PracticeEngine
import dev.daz.pianotrainer.score.PracticeHandFilter
import dev.daz.pianotrainer.score.PracticeHistoryRepository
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

@Composable
fun PracticeScreen(
    scoreId: String,
    score: Score,
    initialPrefs: SavedScorePrefs,
    onSavePrefs: (SavedScorePrefs) -> Unit,
    onRenameScore: (String) -> Unit = {},
    darkSheetMusic: Boolean = false,
    onToggleDarkSheetMusic: () -> Unit = {},
    minHitVelocity: Int = 1,
    durationTrackingEnabled: Boolean = true,
    midiManager: MidiConnectionManager,
    onBackToLibrary: () -> Unit,
    onOpenMidiSheet: () -> Unit,
    onOpenGlobalSettings: () -> Unit = {},
) {
    val currentMinHitVelocity by rememberUpdatedState(minHitVelocity)
    val currentDurationTracking by rememberUpdatedState(durationTrackingEnabled)
    val connectedDevice by midiManager.connectedDevice.collectAsState()
    val canSendMidi by midiManager.canSendMidi.collectAsState()
    val activeNotes by midiManager.activeNotes.collectAsState()
    val sustainPedal by midiManager.sustainPedal.collectAsState()

    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()
    val recordingRepository = remember(context) { MidiRecordingRepository(context) }
    val historyRepository = remember(context) { PracticeHistoryRepository(context) }
    val globalPrefs = remember(context) { ScorePrefsRepository(context) }

    var trackAssignments by remember(scoreId) { mutableStateOf(initialPrefs.trackAssignments) }
    var splitPoint by remember(scoreId) { mutableStateOf(initialPrefs.splitPoint) }
    var tempoPercent by remember(scoreId) { mutableStateOf(initialPrefs.tempoPercent) }

    var showTracksSheet by remember(scoreId) { mutableStateOf(false) }
    var showInsightsSheet by remember(scoreId) { mutableStateOf(false) }
    var showToolsSheet by remember(scoreId) { mutableStateOf(false) }
    var showRenameDialog by remember(scoreId) { mutableStateOf(false) }
    var showRecordingsSheet by remember { mutableStateOf(false) }

    var tempoMode by remember(scoreId) { mutableStateOf(false) }
    var isTempoPlaying by remember(scoreId) { mutableStateOf(false) }
    var synthAudioEnabled by remember(scoreId) { mutableStateOf(false) }
    var sendToPiano by remember(scoreId) { mutableStateOf(false) }
    var metronomeClickEnabled by remember(scoreId) { mutableStateOf(false) }
    var beatPulseOn by remember { mutableStateOf(false) }

    val rhythmTracker = remember(scoreId) { RhythmTracker() }
    var rhythmSummary by remember(scoreId) { mutableStateOf(RhythmSummary()) }
    val durationTracker = remember(scoreId) { DurationTracker() }
    var durationSummary by remember(scoreId) { mutableStateOf(DurationSummary()) }
    var expectedStepAtMs by remember(scoreId) { mutableStateOf(0L) }

    var pianoVoice by remember {
        mutableStateOf(
            runCatching { PianoVoice.valueOf(globalPrefs.loadPianoVoice()) }.getOrDefault(PianoVoice.GRAND),
        )
    }
    val synth = remember { SimplePianoSynth(initialVoice = pianoVoice) }
    LaunchedEffect(pianoVoice) { synth.voice = pianoVoice }
    DisposableEffect(Unit) { onDispose { synth.release() } }

    var simpleMode by remember { mutableStateOf(globalPrefs.loadSimpleMode()) }
    var autoFingering by remember(scoreId) { mutableStateOf(false) }
    var fingeringOverrides by remember(scoreId) { mutableStateOf(globalPrefs.loadFingeringOverrides(scoreId)) }
    var editingFingeringNote by remember(scoreId) { mutableStateOf<NoteEvent?>(null) }

    val recorder = remember { MidiRecorder() }
    var isRecording by remember { mutableStateOf(false) }
    var recordingElapsedSec by remember { mutableStateOf(0) }
    var pendingSave by remember { mutableStateOf<Pair<FinishedRecording, String>?>(null) }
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

    // Update live recording timer while recording.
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
    var showQuickSettings by remember { mutableStateOf(false) }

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
        val chordNoteOnNanos = HashMap<Int, Long>()

        midiManager.events.collect { event ->
            recorder.record(event)
            val isBelowCutoff = event is MidiEvent.NoteOn && event.velocity < currentMinHitVelocity
            val before = engine.snapshot()
            val after = when {
                isBelowCutoff -> before
                event is MidiEvent.NoteOn -> engine.onNoteOn(event.note)
                event is MidiEvent.NoteOff -> engine.onNoteOff(event.note)
                else -> before
            }

            if (event is MidiEvent.ControlChange && event.controller == 64 && currentDurationTracking) {
                if (durationTracker.onSustainPedal(event.value, System.currentTimeMillis())) {
                    durationSummary = durationTracker.summary()
                }
            }

            if (event is MidiEvent.NoteOff && currentDurationTracking) {
                if (durationTracker.onNoteOff(event.note, System.currentTimeMillis())) {
                    durationSummary = durationTracker.summary()
                }
            }

            if (event is MidiEvent.NoteOn && !isBelowCutoff) {
                val nowMs = System.currentTimeMillis()
                if (event.note in before.expectedPitches) {
                    val ts = event.timestampNanos.takeIf { it > 0L } ?: System.nanoTime()
                    chordNoteOnNanos.putIfAbsent(event.note, ts)
                    if (currentDurationTracking) {
                        val expectedNote = engine.steps().getOrNull(before.stepIndex)
                            ?.notes?.firstOrNull { it.event.pitch == event.note }
                        if (expectedNote != null) {
                            val scale = (tempoPercent / 100.0).coerceAtLeast(0.25)
                            durationTracker.onNoteOn(event.note, nowMs, expectedNote.event.durationMs / scale)
                        }
                    }
                }
                if (tempoMode && isTempoPlaying && expectedStepAtMs > 0L && event.note in before.expectedPitches) {
                    if (rhythmTracker.recordHit(nowMs, expectedStepAtMs)) {
                        rhythmSummary = rhythmTracker.summary()
                    }
                }
                val advanced = after.stepIndex != before.stepIndex || (after.isComplete && !before.isComplete)
                if (advanced) {
                    if (chordNoteOnNanos.size >= 2) {
                        insightsTracker.recordChordTiming(chordNoteOnNanos)
                    }
                    chordNoteOnNanos.clear()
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

    // Close sub-modes (Quick Settings / Tools / Tracks / Insights / Recordings sheet / bar loop selection) on back before exiting PracticeScreen.
    BackHandler(enabled = showQuickSettings || showToolsSheet || showTracksSheet || showInsightsSheet || showRecordingsSheet || isSelectingLoop) {
        when {
            showQuickSettings -> showQuickSettings = false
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
            PracticeTopBar(
                scoreTitle = score.title,
                handFilter = handFilter,
                snapshot = snapshot,
                isSelectingLoop = isSelectingLoop,
                pendingLoopRange = pendingLoopRange,
                activeLoopRange = activeLoopRange,
                isTempoPlaying = isTempoPlaying,
                isRecording = isRecording,
                recordingElapsedSec = recordingElapsedSec,
                connectedDeviceLabel = connectedDevice?.let { "${it.name} · ${it.transport.name}" },
                onBackToLibrary = onBackToLibrary,
                onOpenRename = { showRenameDialog = true },
                onConfirmLoop = {
                    val r = pendingLoopRange
                    if (r != null) {
                        engine.setMeasureLoop(r.first, r.last)
                        snapshot = engine.snapshot()
                    }
                    isSelectingLoop = false
                },
                onCancelLoop = {
                    isSelectingLoop = false
                    pendingLoopRange = null
                },
                onPreviousMeasure = {
                    engine.previousMeasure()
                    snapshot = engine.snapshot()
                },
                onStartLoopSelection = {
                    pendingLoopRange = activeLoopRange ?: (snapshot.currentMeasure..snapshot.currentMeasure)
                    isSelectingLoop = true
                },
                onClearLoop = {
                    val currentBar = snapshot.currentMeasure
                    engine.setMeasureLoop(null, null)
                    pendingLoopRange = null
                    jumpToMeasure(currentBar)
                },
                onNextMeasure = {
                    engine.nextMeasure()
                    snapshot = engine.snapshot()
                },
                onTogglePlay = {
                    if (isTempoPlaying) {
                        isTempoPlaying = false
                    } else {
                        tempoMode = true
                        synthAudioEnabled = true
                        isTempoPlaying = true
                    }
                },
                onToggleRecord = {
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
                onOpenTools = { showToolsSheet = true },
                onOpenGlobalSettings = onOpenGlobalSettings,
                onOpenMidiSheet = onOpenMidiSheet,
            )

            if (tempoMode) {
                PracticeTempoBar(
                    isTempoPlaying = isTempoPlaying,
                    synthAudioEnabled = synthAudioEnabled,
                    pianoVoice = pianoVoice,
                    metronomeClickEnabled = metronomeClickEnabled,
                    canSendMidi = canSendMidi,
                    sendToPiano = sendToPiano,
                    beatPulseOn = beatPulseOn,
                    tempoPercent = tempoPercent,
                    initialBpm = score.initialBpm,
                    rhythmSummary = rhythmSummary,
                    durationSummary = durationSummary,
                    durationTrackingEnabled = durationTrackingEnabled,
                    onToggleTempoPlaying = { isTempoPlaying = !isTempoPlaying },
                    onToggleSynthAudio = { synthAudioEnabled = !synthAudioEnabled },
                    onTogglePianoVoice = {
                        val next = if (pianoVoice == PianoVoice.GRAND) PianoVoice.FELT else PianoVoice.GRAND
                        pianoVoice = next
                        globalPrefs.savePianoVoice(next.name)
                    },
                    onToggleMetronomeClick = { metronomeClickEnabled = !metronomeClickEnabled },
                    onToggleSendToPiano = { sendToPiano = !sendToPiano },
                    onTempoPercentChange = { tempoPercent = it },
                )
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
                darkSheet = darkSheetMusic,
                isSelectingLoop = isSelectingLoop,
                pendingLoopRange = pendingLoopRange,
                activeLoopRange = activeLoopRange,
                onMeasureTapped = ::handleMeasureTap,
                onNoteLongPressed = { noteEvent -> editingFingeringNote = noteEvent },
                onDoubleTap = {
                    if (!isSelectingLoop) showQuickSettings = true
                },
                onTripleTap = { tappedBar ->
                    val startBar = tappedBar ?: snapshot.currentMeasure
                    pendingLoopRange = activeLoopRange ?: (startBar..startBar)
                    isSelectingLoop = true
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .clip(RoundedCornerShape(14.dp))
                    .border(
                        width = if (isSelectingLoop) 2.dp else 1.dp,
                        color = when {
                            isSelectingLoop -> Color(0xFFC98A00)
                            darkSheetMusic -> Color(0xFF2B3240)
                            else -> Color(0xFFD6D1C7)
                        },
                        shape = RoundedCornerShape(14.dp),
                    ),
            )

            // Bottom readout + 88-key visualizer (hidden completely in Simple Mode)
            if (!simpleMode) {
                PracticeBottomReadout(
                    snapshot = snapshot,
                    sustainPedal = sustainPedal,
                )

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

    if (showQuickSettings) {
        QuickPracticeSettingsDialog(
            handFilter = handFilter,
            tempoMode = tempoMode,
            isTempoPlaying = isTempoPlaying,
            simpleMode = simpleMode,
            darkSheetMusic = darkSheetMusic,
            autoFingering = autoFingering,
            hasActiveLoop = activeLoopRange != null,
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
            onTogglePlay = {
                if (isTempoPlaying) {
                    isTempoPlaying = false
                } else {
                    tempoMode = true
                    synthAudioEnabled = true
                    isTempoPlaying = true
                }
            },
            onToggleSimpleMode = {
                val next = !simpleMode
                simpleMode = next
                globalPrefs.saveSimpleMode(next)
            },
            onToggleDarkSheetMusic = onToggleDarkSheetMusic,
            onToggleAutoFingering = { autoFingering = !autoFingering },
            onStartLoopSelection = {
                pendingLoopRange = activeLoopRange ?: (snapshot.currentMeasure..snapshot.currentMeasure)
                isSelectingLoop = true
            },
            onResetToBeginning = {
                engine.reset()
                snapshot = engine.snapshot()
            },
            onOpenGlobalSettings = onOpenGlobalSettings,
            onOpenFullTools = { showToolsSheet = true },
            onDismiss = { showQuickSettings = false },
        )
    }

    if (showToolsSheet) {
        PracticeToolsSheet(
            handFilter = handFilter,
            tempoMode = tempoMode,
            tempoPercent = tempoPercent,
            simpleMode = simpleMode,
            darkSheetMusic = darkSheetMusic,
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
            onToggleDarkSheetMusic = onToggleDarkSheetMusic,
            onToggleAutoFingering = { autoFingering = !autoFingering },
            onOpenTracks = { showTracksSheet = true },
            onOpenInsights = { showInsightsSheet = true },
            onOpenTakes = {
                recordingStatus = null
                coroutineScope.launch {
                    recordings = withContext(Dispatchers.IO) { recordingRepository.listRecordings() }
                }
                showRecordingsSheet = true
            },
            onOpenGlobalSettings = onOpenGlobalSettings,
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
            onSplitPointChange = { newSplit -> splitPoint = newSplit },
            onDismiss = { showTracksSheet = false },
        )
    }

    if (showInsightsSheet) {
        val summary = remember(insightsVersion) { insightsTracker.summary() }
        val crossPiece = remember(insightsVersion) { historyRepository.loadCrossPieceSummary() }
        val coachReport = remember(summary, score) {
            PracticeCoach.analyze(summary, score.initialKeySignature)
        }
        TroubleSpotsSheet(
            summary = summary,
            crossPiece = crossPiece,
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
        EditFingeringDialog(
            note = note,
            currentFingering = currentOverride,
            onSelectFingering = { f ->
                val updated = fingeringOverrides + (overrideKey to f)
                fingeringOverrides = updated
                globalPrefs.saveFingeringOverrides(scoreId, updated)
                editingFingeringNote = null
            },
            onClearFingering = {
                val updated = fingeringOverrides - overrideKey
                fingeringOverrides = updated
                globalPrefs.saveFingeringOverrides(scoreId, updated)
                editingFingeringNote = null
            },
            onDismiss = { editingFingeringNote = null },
        )
    }

    if (showRenameDialog) {
        RenameScoreDialog(
            scoreId = scoreId,
            currentTitle = score.title,
            onSave = { trimmed ->
                onRenameScore(trimmed)
                showRenameDialog = false
            },
            onDismiss = { showRenameDialog = false },
        )
    }
}
