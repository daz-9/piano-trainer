package dev.daz.pianotrainer.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.daz.pianotrainer.score.DrillConfig
import dev.daz.pianotrainer.score.DrillGenerator
import dev.daz.pianotrainer.score.DrillHands
import dev.daz.pianotrainer.score.DrillMode
import dev.daz.pianotrainer.score.DrillPattern
import dev.daz.pianotrainer.score.Score

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DrillsDialog(
    onStartDrill: (Score) -> Unit,
    onDismiss: () -> Unit,
) {
    var rootPc by remember { mutableStateOf(0) }
    var mode by remember { mutableStateOf(DrillMode.MAJOR) }
    var pattern by remember { mutableStateOf(DrillPattern.SCALE) }
    var octaves by remember { mutableStateOf(1) }
    var hands by remember { mutableStateOf(DrillHands.BOTH) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surface,
        titleContentColor = MaterialTheme.colorScheme.onSurface,
        textContentColor = MaterialTheme.colorScheme.onSurface,
        title = {
            Text(
                text = "Scales, Arpeggios & Chords",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
            )
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Root", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        DrillGenerator.ROOT_NAMES.forEachIndexed { idx, name ->
                            FilterChip(
                                selected = rootPc == idx,
                                onClick = { rootPc = idx },
                                shape = RoundedCornerShape(14.dp),
                                label = { Text(name) },
                            )
                        }
                    }
                }

                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Mode", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        DrillMode.entries.forEach { m ->
                            FilterChip(
                                selected = mode == m,
                                onClick = { mode = m },
                                shape = RoundedCornerShape(14.dp),
                                label = { Text(m.label) },
                            )
                        }
                    }
                }

                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Pattern", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        DrillPattern.entries.forEach { p ->
                            FilterChip(
                                selected = pattern == p,
                                onClick = { pattern = p },
                                shape = RoundedCornerShape(14.dp),
                                label = { Text(p.label) },
                            )
                        }
                    }
                }

                Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    if (pattern != DrillPattern.TRIADS) {
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text("Octaves", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                listOf(1, 2).forEach { o ->
                                    FilterChip(
                                        selected = octaves == o,
                                        onClick = { octaves = o },
                                        shape = RoundedCornerShape(14.dp),
                                        label = { Text("$o") },
                                    )
                                }
                            }
                        }
                    }
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("Hands", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            DrillHands.entries.forEach { h ->
                                FilterChip(
                                    selected = hands == h,
                                    onClick = { hands = h },
                                    shape = RoundedCornerShape(14.dp),
                                    label = { Text(h.label) },
                                )
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val drillScore = DrillGenerator.build(
                        DrillConfig(
                            rootPitchClass = rootPc,
                            mode = mode,
                            pattern = pattern,
                            octaves = octaves,
                            hands = hands,
                        ),
                    )
                    onStartDrill(drillScore)
                },
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary,
                ),
            ) {
                Text("Start Drill")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        },
    )
}
