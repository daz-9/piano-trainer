package dev.daz.pianotrainer.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Text
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.daz.pianotrainer.score.PracticeHandFilter

/**
 * Houses secondary practice controls so the main sheet-music screen stays calm and uncluttered.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PracticeToolsSheet(
    handFilter: PracticeHandFilter,
    tempoMode: Boolean,
    tempoPercent: Int,
    simpleMode: Boolean,
    darkSheetMusic: Boolean,
    autoFingering: Boolean,
    onHandFilterChange: (PracticeHandFilter) -> Unit,
    onToggleTempoMode: () -> Unit,
    onToggleSimpleMode: () -> Unit,
    onToggleDarkSheetMusic: () -> Unit,
    onToggleAutoFingering: () -> Unit,
    onOpenTracks: () -> Unit,
    onOpenInsights: () -> Unit,
    onOpenTakes: () -> Unit,
    onOpenGlobalSettings: () -> Unit,
    onReset: () -> Unit,
    onDismiss: () -> Unit,
) {
    val sheetState = rememberBottomSheetState(
        initialValue = SheetValue.Hidden,
        enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded),
    )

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
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Text(
                text = "Practice Controls",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.SemiBold,
                color = Color(0xFFF0F2F5),
            )

            // Hands
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "Hands",
                    style = MaterialTheme.typography.labelLarge,
                    color = Color(0xFF8CC0FF),
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    for (option in PracticeHandFilter.entries) {
                        val label = when (option) {
                            PracticeHandFilter.BOTH -> "Both Hands"
                            PracticeHandFilter.RIGHT -> "Right Only"
                            PracticeHandFilter.LEFT -> "Left Only"
                        }
                        FilterChip(
                            selected = handFilter == option,
                            onClick = { onHandFilterChange(option) },
                            label = { Text(label) },
                        )
                    }
                }
            }

            // Mode
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "Pacing Mode",
                    style = MaterialTheme.typography.labelLarge,
                    color = Color(0xFF8CC0FF),
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = !tempoMode,
                        onClick = { if (tempoMode) onToggleTempoMode() },
                        label = { Text("Wait for Note") },
                    )
                    FilterChip(
                        selected = tempoMode,
                        onClick = { if (!tempoMode) onToggleTempoMode() },
                        label = { Text("Tempo Guide ($tempoPercent%)") },
                    )
                }
            }

            // Display layout
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "Display",
                    style = MaterialTheme.typography.labelLarge,
                    color = Color(0xFF8CC0FF),
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = !simpleMode,
                        onClick = { if (simpleMode) onToggleSimpleMode() },
                        label = { Text("Full (with Piano)") },
                    )
                    FilterChip(
                        selected = simpleMode,
                        onClick = { if (!simpleMode) onToggleSimpleMode() },
                        label = { Text("Simple Mode (Sheet Only)") },
                    )
                    FilterChip(
                        selected = darkSheetMusic,
                        onClick = onToggleDarkSheetMusic,
                        label = { Text("Dark Sheet") },
                    )
                    FilterChip(
                        selected = autoFingering,
                        onClick = onToggleAutoFingering,
                        label = { Text("Auto-Fingering (.mid)") },
                    )
                }
            }

            HorizontalDivider(color = Color(0xFF262B36))

            // Quick navigation into dedicated submenus
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                ToolRow(
                    title = "Tracks & Hand Split",
                    subtitle = "Assign score tracks to Right, Left, Both, or Mute",
                    onClick = {
                        onDismiss()
                        onOpenTracks()
                    },
                )
                ToolRow(
                    title = "Insights & Practice Coach",
                    subtitle = "Trouble spots, diagnoses, and 1-tap suggested drills",
                    onClick = {
                        onDismiss()
                        onOpenInsights()
                    },
                )
                ToolRow(
                    title = "MIDI Recordings (Takes)",
                    subtitle = "Browse, export, or delete saved .mid takes",
                    onClick = {
                        onDismiss()
                        onOpenTakes()
                    },
                )
                ToolRow(
                    title = "Global Settings",
                    subtitle = "Minimum hit velocity cutoff, themes, and sheet appearance",
                    onClick = {
                        onDismiss()
                        onOpenGlobalSettings()
                    },
                )
                ToolRow(
                    title = "Reset to Beginning",
                    subtitle = "Jump back to bar 1 and clear held-key state",
                    onClick = {
                        onReset()
                        onDismiss()
                    },
                )
            }
        }
    }
}

@Composable
private fun ToolRow(
    title: String,
    subtitle: String,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(Color(0xFF202530))
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyLarge,
                color = Color(0xFFF0F2F5),
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.labelSmall,
                color = Color(0xFF9AA3B2),
            )
        }
        Text(
            text = "›",
            style = MaterialTheme.typography.titleLarge,
            color = Color(0xFF7CB7FF),
        )
    }
}
