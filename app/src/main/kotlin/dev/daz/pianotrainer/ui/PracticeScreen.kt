package dev.daz.pianotrainer.ui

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
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.daz.pianotrainer.midi.MidiConnectionManager
import dev.daz.pianotrainer.midi.MidiConstants
import dev.daz.pianotrainer.midi.MidiEvent
import dev.daz.pianotrainer.score.HandAssignment
import dev.daz.pianotrainer.score.NotationMapper
import dev.daz.pianotrainer.score.PracticeEngine
import dev.daz.pianotrainer.score.PracticeHandFilter
import dev.daz.pianotrainer.score.Score

@Composable
fun PracticeScreen(
    score: Score,
    midiManager: MidiConnectionManager,
    onBackToLibrary: () -> Unit,
    onOpenMidiSheet: () -> Unit,
) {
    val connectedDevice by midiManager.connectedDevice.collectAsState()
    val activeNotes by midiManager.activeNotes.collectAsState()
    val sustainPedal by midiManager.sustainPedal.collectAsState()

    var trackAssignments by remember(score) { mutableStateOf<Map<Int, HandAssignment>>(emptyMap()) }
    var splitPoint by remember(score) { mutableStateOf(60) }
    var showTracksSheet by remember(score) { mutableStateOf(false) }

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

    // Subscribe to live MIDI NoteOn / NoteOff events to drive wait-for-note verification.
    LaunchedEffect(engine, midiManager) {
        midiManager.events.collect { event ->
            snapshot = when (event) {
                is MidiEvent.NoteOn -> engine.onNoteOn(event.note)
                is MidiEvent.NoteOff -> engine.onNoteOff(event.note)
                else -> snapshot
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
}
