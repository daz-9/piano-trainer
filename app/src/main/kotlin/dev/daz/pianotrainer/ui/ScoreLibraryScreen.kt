package dev.daz.pianotrainer.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.daz.pianotrainer.midi.MidiConnectionManager
import dev.daz.pianotrainer.score.StoredScoreEntry

/**
 * Material 3 Expressive (M3E) landscape score selection menu.
 * Calm, high-contrast dark palette tuned for tablet music-stand reading.
 */
@Composable
fun ScoreLibraryScreen(
    midiManager: MidiConnectionManager,
    scores: List<StoredScoreEntry>,
    importStatus: String?,
    onImportUri: (android.net.Uri) -> Unit,
    onOpenScore: (StoredScoreEntry) -> Unit,
    onDeleteScore: (StoredScoreEntry) -> Unit,
    onOpenMidiSheet: () -> Unit,
) {
    val connectedDevice by midiManager.connectedDevice.collectAsState()
    var filterImportedOnly by remember { mutableStateOf(false) }

    // Include */* fallback because Android browsers often tag downloaded .mid files inconsistently.
    val importLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri != null) onImportUri(uri)
    }

    val visibleScores = if (filterImportedOnly) {
        scores.filter { !it.isSample }
    } else {
        scores
    }

    Surface(
        modifier = Modifier.fillMaxSize(),
        color = Color(0xFF0E1014),
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .safeDrawingPadding()
                .padding(horizontal = 28.dp, vertical = 18.dp),
            verticalArrangement = Arrangement.spacedBy(18.dp),
        ) {
            // Expressive header bar
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Score Library",
                        style = MaterialTheme.typography.headlineLarge,
                        fontWeight = FontWeight.Bold,
                        color = Color(0xFFF3F5F8),
                    )
                    Text(
                        text = "Import .mid or MusicXML (.musicxml / .mxl) from MuseScore, or practice the built-in sample.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = Color(0xFF8E98A8),
                    )
                }

                Row(
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    MidiStatusPill(
                        connectedName = connectedDevice?.let { "${it.name} · ${it.transport.name}" },
                        onClick = onOpenMidiSheet,
                    )

                    Button(
                        onClick = {
                            importLauncher.launch(
                                arrayOf(
                                    "audio/midi",
                                    "audio/x-midi",
                                    "application/vnd.recordare.musicxml+xml",
                                    "application/vnd.recordare.musicxml",
                                    "text/xml",
                                    "*/*",
                                ),
                            )
                        },
                        shape = RoundedCornerShape(22.dp),
                        contentPadding = PaddingValues(horizontal = 22.dp, vertical = 12.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = Color(0xFF5BA4FC),
                            contentColor = Color(0xFF07111C),
                        ),
                    ) {
                        Text(
                            text = "Import Score",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                }
            }

            // Filter chips + optional import feedback
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                FilterChip(
                    selected = !filterImportedOnly,
                    onClick = { filterImportedOnly = false },
                    shape = RoundedCornerShape(16.dp),
                    label = { Text("All (${scores.size})") },
                )
                FilterChip(
                    selected = filterImportedOnly,
                    onClick = { filterImportedOnly = true },
                    shape = RoundedCornerShape(16.dp),
                    label = { Text("Imported (${scores.count { !it.isSample }})") },
                )

                if (importStatus != null) {
                    Spacer(modifier = Modifier.weight(1f))
                    Text(
                        text = importStatus,
                        style = MaterialTheme.typography.bodySmall,
                        color = Color(0xFF9BE7B7),
                    )
                }
            }

            // Responsive landscape grid of M3E score cards
            if (visibleScores.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                        .clip(RoundedCornerShape(28.dp))
                        .background(Color(0xFF141820)),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = "No imported scores yet — tap \"Import .mid\" above to add one.",
                        style = MaterialTheme.typography.bodyLarge,
                        color = Color(0xFF8E98A8),
                    )
                }
            } else {
                LazyVerticalGrid(
                    columns = GridCells.Adaptive(minSize = 310.dp),
                    modifier = Modifier.weight(1f),
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    items(visibleScores, key = { it.id }) { entry ->
                        ScoreCard(
                            entry = entry,
                            onOpen = { onOpenScore(entry) },
                            onDelete = { onDeleteScore(entry) },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ScoreCard(
    entry: StoredScoreEntry,
    onOpen: () -> Unit,
    onDelete: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(28.dp))
            .background(Color(0xFF161A22))
            .border(1.dp, Color(0xFF262C39), RoundedCornerShape(28.dp))
            .clickable(onClick = onOpen)
            .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.Top,
        ) {
            Text(
                text = entry.title,
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.SemiBold,
                color = Color(0xFFF3F5F8),
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            if (entry.isSample) {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .background(Color(0xFF223047))
                        .padding(horizontal = 10.dp, vertical = 4.dp),
                ) {
                    Text(
                        text = "Sample",
                        style = MaterialTheme.typography.labelSmall,
                        color = Color(0xFF8CC0FF),
                    )
                }
            }
        }

        // Compact metadata badges
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            MetaChip(entry.timeSig)
            MetaChip(entry.keySig)
            MetaChip("${entry.bpm} BPM")
            MetaChip("${entry.noteCount} notes")
        }

        Spacer(modifier = Modifier.height(2.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Button(
                onClick = onOpen,
                shape = RoundedCornerShape(20.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = Color(0xFF283244),
                    contentColor = Color(0xFFEAF2FF),
                ),
            ) {
                Text("Practice")
            }

            if (!entry.isSample) {
                TextButton(onClick = onDelete) {
                    Text("Remove", color = Color(0xFFB38A8A))
                }
            }
        }
    }
}

@Composable
private fun MetaChip(text: String) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(10.dp))
            .background(Color(0xFF202530))
            .padding(horizontal = 9.dp, vertical = 4.dp),
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall,
            color = Color(0xFFB4BDCB),
        )
    }
}

@Composable
fun MidiStatusPill(
    connectedName: String?,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .background(if (connectedName != null) Color(0xFF1B2E25) else Color(0xFF1B1F28))
            .border(
                width = 1.dp,
                color = if (connectedName != null) Color(0xFF3E7A58) else Color(0xFF323946),
                shape = RoundedCornerShape(50),
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Box(
            modifier = Modifier
                .size(8.dp)
                .clip(CircleShape)
                .background(if (connectedName != null) Color(0xFF5BD187) else Color(0xFF8C96A6)),
        )
        Text(
            text = connectedName ?: "Connect MIDI",
            style = MaterialTheme.typography.labelLarge,
            color = if (connectedName != null) Color(0xFF9BE7B7) else Color(0xFFD6DAE2),
        )
    }
}
