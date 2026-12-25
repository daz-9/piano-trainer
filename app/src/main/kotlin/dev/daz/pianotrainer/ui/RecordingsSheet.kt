package dev.daz.pianotrainer.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.daz.pianotrainer.midi.StoredRecording

@Composable
fun SaveRecordingDialog(
    defaultName: String,
    noteCount: Int,
    durationSec: Int,
    onSave: (customName: String?) -> Unit,
    onDiscard: () -> Unit,
) {
    var name by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDiscard,
        containerColor = Color(0xFF1A1F28),
        titleContentColor = Color(0xFFF3F5F8),
        textContentColor = Color(0xFFD6DAE2),
        title = { Text("Save MIDI Recording") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "$noteCount notes · ${formatDuration(durationSec)}",
                    style = MaterialTheme.typography.bodySmall,
                    color = Color(0xFF9AA3B2),
                )
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("Name (optional)") },
                    placeholder = { Text(defaultName, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Text(
                    text = "Leave blank to save as:\n$defaultName.mid",
                    style = MaterialTheme.typography.labelSmall,
                    fontFamily = FontFamily.Monospace,
                    color = Color(0xFF8E98A8),
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { onSave(name.trim().ifBlank { null }) },
                colors = ButtonDefaults.buttonColors(
                    containerColor = Color(0xFF5BA4FC),
                    contentColor = Color(0xFF07111C),
                ),
            ) {
                Text("Save")
            }
        },
        dismissButton = {
            TextButton(onClick = onDiscard) {
                Text("Discard", color = Color(0xFFE08C8C))
            }
        },
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RecordingsSheet(
    recordings: List<StoredRecording>,
    statusMessage: String?,
    onRename: (recording: StoredRecording, newName: String) -> Unit,
    onExport: (recording: StoredRecording, destinationUri: android.net.Uri) -> Unit,
    onDelete: (StoredRecording) -> Unit,
    onDismiss: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var pendingExport by remember { mutableStateOf<StoredRecording?>(null) }
    var renamingRecording by remember { mutableStateOf<StoredRecording?>(null) }

    val exportLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("audio/midi"),
    ) { uri ->
        val rec = pendingExport
        pendingExport = null
        if (uri != null && rec != null) {
            onExport(rec, uri)
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = Color(0xFF161920),
        contentColor = Color(0xFFF0F2F5),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Column {
                Text(
                    text = "MIDI Recordings",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = Color(0xFFF0F2F5),
                )
                Text(
                    text = statusMessage ?: "Unnamed takes use ISO UTC timestamp + score name for sorting.",
                    style = MaterialTheme.typography.bodySmall,
                    color = if (statusMessage != null) Color(0xFF9BE7B7) else Color(0xFF9AA3B2),
                )
            }

            if (recordings.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(Color(0xFF12151B))
                        .padding(24.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = "No recordings yet — tap \"Record\" during practice to capture a take.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = Color(0xFF8C96A6),
                    )
                }
            } else {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 360.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    items(recordings, key = { it.id }) { rec ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(14.dp))
                                .background(Color(0xFF202530))
                                .padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = rec.displayName,
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontFamily = FontFamily.Monospace,
                                    color = Color(0xFFF0F2F5),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = "${rec.noteCount} notes · ${formatDuration(rec.durationSec)}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = Color(0xFF9AA3B2),
                                )
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                TextButton(onClick = { renamingRecording = rec }) {
                                    Text("Rename", color = Color(0xFF9BC6FF))
                                }
                                OutlinedButton(
                                    onClick = {
                                        pendingExport = rec
                                        exportLauncher.launch(rec.fileName)
                                    },
                                ) {
                                    Text("Export")
                                }
                                TextButton(onClick = { onDelete(rec) }) {
                                    Text("Delete", color = Color(0xFFE08C8C))
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    renamingRecording?.let { rec ->
        var editedName by remember(rec.id) { mutableStateOf(rec.displayName) }
        val trimmed = editedName.trim()
        AlertDialog(
            onDismissRequest = { renamingRecording = null },
            containerColor = Color(0xFF1A1F28),
            titleContentColor = Color(0xFFF3F5F8),
            textContentColor = Color(0xFFD6DAE2),
            title = { Text("Rename Recording") },
            text = {
                OutlinedTextField(
                    value = editedName,
                    onValueChange = { editedName = it },
                    label = { Text("Name") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        onRename(rec, trimmed)
                        renamingRecording = null
                    },
                    enabled = trimmed.isNotEmpty() && trimmed != rec.displayName,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = Color(0xFF5BA4FC),
                        contentColor = Color(0xFF07111C),
                    ),
                ) {
                    Text("Save")
                }
            },
            dismissButton = {
                TextButton(onClick = { renamingRecording = null }) {
                    Text("Cancel")
                }
            },
        )
    }
}

fun formatDuration(totalSec: Int): String {
    val s = totalSec.coerceAtLeast(0)
    return "%02d:%02d".format(s / 60, s % 60)
}
