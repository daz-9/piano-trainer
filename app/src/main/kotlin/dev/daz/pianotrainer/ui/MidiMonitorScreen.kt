package dev.daz.pianotrainer.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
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
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.daz.pianotrainer.midi.MidiConnectionManager
import dev.daz.pianotrainer.midi.MidiConstants

@Composable
fun MidiMonitorScreen(
    midiManager: MidiConnectionManager,
) {
    val connectedDevice by midiManager.connectedDevice.collectAsState()
    val activeNotes by midiManager.activeNotes.collectAsState()
    val sustainPedal by midiManager.sustainPedal.collectAsState()

    var showMidiSheet by remember { mutableStateOf(false) }

    Surface(
        modifier = Modifier.fillMaxSize(),
        color = Color(0xFF0E1014),
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .safeDrawingPadding()
                .padding(horizontal = 20.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // Minimal persistent top bar: title + MIDI connection status pill
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = "Piano Trainer",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = Color(0xFFF0F2F5),
                )

                // Persistent MIDI status pill — opens dedicated MIDI submenu
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .background(
                            if (connectedDevice != null) Color(0xFF1B2E25) else Color(0xFF1B1F28),
                        )
                        .border(
                            width = 1.dp,
                            color = if (connectedDevice != null) Color(0xFF3E7A58) else Color(0xFF323946),
                            shape = RoundedCornerShape(50),
                        )
                        .clickable { showMidiSheet = true }
                        .padding(horizontal = 14.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(8.dp)
                            .clip(CircleShape)
                            .background(
                                if (connectedDevice != null) Color(0xFF5BD187) else Color(0xFF8C96A6),
                            ),
                    )
                    Text(
                        text = connectedDevice?.let { "${it.name} · ${it.transport.name}" } ?: "Connect MIDI",
                        style = MaterialTheme.typography.labelLarge,
                        color = if (connectedDevice != null) Color(0xFF9BE7B7) else Color(0xFFD6DAE2),
                    )
                }
            }

            // Main Sheet Music Stage (clean open canvas ready for grand-staff notation)
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .clip(RoundedCornerShape(16.dp))
                    .background(Color(0xFF13161C))
                    .border(
                        width = 1.dp,
                        color = Color(0xFF232833),
                        shape = RoundedCornerShape(16.dp),
                    ),
                contentAlignment = Alignment.Center,
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        text = "Sheet Music",
                        style = MaterialTheme.typography.titleMedium,
                        color = Color(0xFFD6DAE2),
                    )
                    Text(
                        text = if (connectedDevice != null) {
                            "Ready — import a .mid score to begin practice"
                        } else {
                            "Tap \"Connect MIDI\" in the top right to pair your piano"
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = Color(0xFF7E8796),
                    )
                }
            }

            // Compact active notes & sustain pedal bar
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 4.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                val noteSummary = if (activeNotes.isEmpty()) {
                    "No keys pressed"
                } else {
                    activeNotes.entries
                        .sortedBy { it.key }
                        .joinToString("  ") { (n, v) -> "${MidiConstants.noteName(n)} ($v)" }
                }
                Text(
                    text = noteSummary,
                    style = MaterialTheme.typography.bodyMedium,
                    color = Color(0xFFD6DAE2),
                    fontFamily = FontFamily.Monospace,
                    modifier = Modifier.weight(1f),
                )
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
                            .width(120.dp)
                            .height(6.dp)
                            .clip(RoundedCornerShape(3.dp)),
                        color = Color(0xFF4F9CF9),
                        trackColor = Color(0xFF2A303C),
                    )
                }
            }

            // Anchored 88-key visualizer
            PianoKeyboardView(
                activeNotes = activeNotes,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(145.dp)
                    .clip(RoundedCornerShape(10.dp)),
            )
        }
    }

    if (showMidiSheet) {
        MidiConnectionSheet(
            midiManager = midiManager,
            onDismiss = { showMidiSheet = false },
        )
    }
}
