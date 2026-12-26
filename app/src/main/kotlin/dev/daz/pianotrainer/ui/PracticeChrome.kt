package dev.daz.pianotrainer.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import dev.daz.pianotrainer.audio.PianoVoice
import dev.daz.pianotrainer.midi.MidiConstants
import dev.daz.pianotrainer.score.ChordDetector
import dev.daz.pianotrainer.score.DurationSummary
import dev.daz.pianotrainer.score.NoteEvent
import dev.daz.pianotrainer.score.PracticeHandFilter
import dev.daz.pianotrainer.score.PracticeSnapshot
import dev.daz.pianotrainer.score.RhythmSummary

@Composable
internal fun PracticeTopBar(
    scoreTitle: String,
    handFilter: PracticeHandFilter,
    snapshot: PracticeSnapshot,
    isSelectingLoop: Boolean,
    pendingLoopRange: IntRange?,
    activeLoopRange: IntRange?,
    isTempoPlaying: Boolean,
    isRecording: Boolean,
    recordingElapsedSec: Int,
    connectedDeviceLabel: String?,
    onBackToLibrary: () -> Unit,
    onOpenRename: () -> Unit,
    onConfirmLoop: () -> Unit,
    onCancelLoop: () -> Unit,
    onPreviousMeasure: () -> Unit,
    onStartLoopSelection: () -> Unit,
    onClearLoop: () -> Unit,
    onNextMeasure: () -> Unit,
    onTogglePlay: () -> Unit,
    onToggleRecord: () -> Unit,
    onOpenTools: () -> Unit,
    onOpenGlobalSettings: () -> Unit,
    onOpenMidiSheet: () -> Unit,
) {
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
                    .clickable(onClick = onOpenRename)
                    .padding(horizontal = 6.dp, vertical = 2.dp),
            ) {
                Text(
                    text = "$scoreTitle ✎",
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
                    onClick = onConfirmLoop,
                    enabled = pendingLoopRange != null,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = Color(0xFF5BD187),
                        contentColor = Color(0xFF0A1A12),
                    ),
                ) {
                    Text("Confirm")
                }
                OutlinedButton(onClick = onCancelLoop) {
                    Text("Cancel")
                }
            } else {
                OutlinedButton(onClick = onPreviousMeasure) {
                    Text("◀")
                }
                FilterChip(
                    selected = activeLoopRange != null,
                    onClick = onStartLoopSelection,
                    label = {
                        Text(
                            activeLoopRange?.let { r ->
                                if (r.first == r.last) "Loop ${r.first}" else "Loop ${r.first}–${r.last}"
                            } ?: "Repeat",
                        )
                    },
                )
                if (activeLoopRange != null) {
                    TextButton(onClick = onClearLoop) {
                        Text("×", color = Color(0xFFE09F9F))
                    }
                }
                OutlinedButton(onClick = onNextMeasure) {
                    Text("▶")
                }
                FilterChip(
                    selected = isTempoPlaying,
                    onClick = onTogglePlay,
                    label = {
                        Text(
                            if (isTempoPlaying) "■ Stop" else "Play",
                            color = if (isTempoPlaying) Color(0xFFFF8F8F) else Color(0xFF7CD49B),
                        )
                    },
                )
                FilterChip(
                    selected = isRecording,
                    onClick = onToggleRecord,
                    label = {
                        Text(
                            if (isRecording) "● ${formatDuration(recordingElapsedSec)}" else "● Rec",
                            color = if (isRecording) Color(0xFFFF8F8F) else Color(0xFFD6DAE2),
                        )
                    },
                )
                OutlinedButton(onClick = onOpenTools) {
                    Text("Tools")
                }
                SettingsGearButton(onClick = onOpenGlobalSettings)
                MidiStatusPill(
                    connectedName = connectedDeviceLabel,
                    onClick = onOpenMidiSheet,
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun PracticeTempoBar(
    isTempoPlaying: Boolean,
    synthAudioEnabled: Boolean,
    pianoVoice: PianoVoice,
    metronomeClickEnabled: Boolean,
    canSendMidi: Boolean,
    sendToPiano: Boolean,
    beatPulseOn: Boolean,
    tempoPercent: Int,
    initialBpm: Double,
    rhythmSummary: RhythmSummary,
    durationSummary: DurationSummary = DurationSummary(),
    durationTrackingEnabled: Boolean = false,
    onToggleTempoPlaying: () -> Unit,
    onToggleSynthAudio: () -> Unit,
    onTogglePianoVoice: () -> Unit,
    onToggleMetronomeClick: () -> Unit,
    onToggleSendToPiano: () -> Unit,
    onTempoPercentChange: (Int) -> Unit,
) {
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
            onClick = onToggleTempoPlaying,
            colors = ButtonDefaults.buttonColors(
                containerColor = Color(0xFF5BA4FC),
                contentColor = Color(0xFF07111C),
            ),
        ) {
            Text(if (isTempoPlaying) "Pause" else "Play")
        }
        FilterChip(
            selected = synthAudioEnabled,
            onClick = onToggleSynthAudio,
            label = { Text(if (synthAudioEnabled) "Sound On" else "Sound Off") },
        )
        if (synthAudioEnabled && !(sendToPiano && canSendMidi)) {
            FilterChip(
                selected = pianoVoice == PianoVoice.GRAND,
                onClick = onTogglePianoVoice,
                label = { Text(if (pianoVoice == PianoVoice.GRAND) "Grand" else "Felt") },
            )
        }
        FilterChip(
            selected = metronomeClickEnabled,
            onClick = onToggleMetronomeClick,
            label = { Text("Click") },
        )
        if (synthAudioEnabled && canSendMidi) {
            FilterChip(
                selected = sendToPiano,
                onClick = onToggleSendToPiano,
                label = { Text(if (sendToPiano) "Out: FP-10" else "Out: Tablet") },
            )
        }
        Box(
            modifier = Modifier
                .size(12.dp)
                .clip(CircleShape)
                .background(if (beatPulseOn) Color(0xFF5BD187) else Color(0xFF2B3240)),
        )
        Text(
            text = "Speed: $tempoPercent% (${(initialBpm * tempoPercent / 100.0).toInt()} BPM)",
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
        if (durationTrackingEnabled && durationSummary.sampleCount > 0) {
            Text(
                text = durationSummary.formatCompact(),
                style = MaterialTheme.typography.labelSmall,
                fontFamily = FontFamily.Monospace,
                color = Color(0xFF9BE7B7),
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
                onTempoPercentChange(((it.toInt() / 5) * 5).coerceIn(25, 120))
            },
            modifier = Modifier.weight(1f),
        )
    }
}

@Composable
internal fun PracticeBottomReadout(
    snapshot: PracticeSnapshot,
    activePitches: Set<Int> = emptySet(),
    sustainPedal: Int,
) {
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
        val heldLabel = if (activePitches.size >= 2) ChordDetector.detect(activePitches) else null
        Row(modifier = Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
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
            if (heldLabel != null) {
                Text(
                    text = "   ·   Held: $heldLabel",
                    style = MaterialTheme.typography.bodyMedium,
                    fontFamily = FontFamily.Monospace,
                    color = Color(0xFF9BE7B7),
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
}

@Composable
internal fun EditFingeringDialog(
    note: NoteEvent,
    currentFingering: Int?,
    onSelectFingering: (Int) -> Unit,
    onClearFingering: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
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
                            selected = currentFingering == f,
                            onClick = { onSelectFingering(f) },
                            label = { Text(f.toString(), fontWeight = FontWeight.Bold) },
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onClearFingering) {
                Text("Clear", color = Color(0xFFE08C8C))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        },
    )
}

@Composable
internal fun RenameScoreDialog(
    scoreId: String,
    currentTitle: String,
    onSave: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    var editedTitle by remember(scoreId, currentTitle) { mutableStateOf(currentTitle) }
    val trimmed = editedTitle.trim()
    AlertDialog(
        onDismissRequest = onDismiss,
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
                onClick = { onSave(trimmed) },
                enabled = trimmed.isNotEmpty() && trimmed != currentTitle,
                colors = ButtonDefaults.buttonColors(
                    containerColor = Color(0xFF5BA4FC),
                    contentColor = Color(0xFF07111C),
                ),
            ) {
                Text("Save")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        },
    )
}

@Composable
internal fun QuickPracticeSettingsDialog(
    handFilter: PracticeHandFilter,
    tempoMode: Boolean,
    isTempoPlaying: Boolean,
    simpleMode: Boolean,
    darkSheetMusic: Boolean,
    autoFingering: Boolean,
    hasActiveLoop: Boolean,
    onHandFilterChange: (PracticeHandFilter) -> Unit,
    onToggleTempoMode: () -> Unit,
    onTogglePlay: () -> Unit,
    onToggleSimpleMode: () -> Unit,
    onToggleDarkSheetMusic: () -> Unit,
    onToggleAutoFingering: () -> Unit,
    onStartLoopSelection: () -> Unit,
    onResetToBeginning: () -> Unit,
    onOpenGlobalSettings: () -> Unit,
    onOpenFullTools: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surface,
        titleContentColor = MaterialTheme.colorScheme.onSurface,
        textContentColor = MaterialTheme.colorScheme.onSurface,
        title = {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "Quick Settings",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                )
                SettingsGearButton(
                    onClick = {
                        onDismiss()
                        onOpenGlobalSettings()
                    },
                )
            }
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = "Hands",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(
                            selected = handFilter == PracticeHandFilter.BOTH,
                            onClick = { onHandFilterChange(PracticeHandFilter.BOTH) },
                            label = { Text("Both") },
                        )
                        FilterChip(
                            selected = handFilter == PracticeHandFilter.RIGHT,
                            onClick = { onHandFilterChange(PracticeHandFilter.RIGHT) },
                            label = { Text("Right") },
                        )
                        FilterChip(
                            selected = handFilter == PracticeHandFilter.LEFT,
                            onClick = { onHandFilterChange(PracticeHandFilter.LEFT) },
                            label = { Text("Left") },
                        )
                    }
                }

                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = "Pacing & Display",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(
                            selected = tempoMode,
                            onClick = onToggleTempoMode,
                            label = { Text("Tempo") },
                        )
                        FilterChip(
                            selected = isTempoPlaying,
                            onClick = onTogglePlay,
                            label = { Text(if (isTempoPlaying) "■ Stop" else "▶ Play") },
                        )
                        FilterChip(
                            selected = simpleMode,
                            onClick = onToggleSimpleMode,
                            label = { Text("Simple") },
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(
                            selected = darkSheetMusic,
                            onClick = onToggleDarkSheetMusic,
                            label = { Text("Dark Sheet") },
                        )
                        FilterChip(
                            selected = autoFingering,
                            onClick = onToggleAutoFingering,
                            label = { Text("Auto-Fingering") },
                        )
                    }
                }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = {
                            onDismiss()
                            onStartLoopSelection()
                        },
                    ) {
                        Text(if (hasActiveLoop) "Edit Loop" else "Repeat Bars")
                    }
                    OutlinedButton(
                        onClick = {
                            onResetToBeginning()
                            onDismiss()
                        },
                    ) {
                        Text("Reset")
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text("Done")
            }
        },
        dismissButton = {
            TextButton(
                onClick = {
                    onDismiss()
                    onOpenFullTools()
                },
            ) {
                Text("All Tools…")
            }
        },
    )
}
