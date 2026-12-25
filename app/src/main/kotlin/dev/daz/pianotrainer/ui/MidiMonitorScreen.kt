package dev.daz.pianotrainer.ui

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
    val isScanning by midiManager.isScanning.collectAsState()
    val discoveredDevices by midiManager.discoveredBleDevices.collectAsState()
    val connectedDevice by midiManager.connectedDevice.collectAsState()
    val activeNotes by midiManager.activeNotes.collectAsState()
    val sustainPedal by midiManager.sustainPedal.collectAsState()
    val statusMessage by midiManager.statusMessage.collectAsState()
    val rawLog by midiManager.recentRawLog.collectAsState()

    var showRawLog by remember { mutableStateOf(false) }

    val bluetoothPermissions = remember {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            arrayOf(
                Manifest.permission.BLUETOOTH_SCAN,
                Manifest.permission.BLUETOOTH_CONNECT,
            )
        } else {
            emptyArray()
        }
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions(),
    ) { results ->
        val granted = results.values.all { it }
        if (granted) {
            midiManager.startBleScan()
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
                .padding(horizontal = 20.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            // Top bar: app title, status, BLE scan / disconnect, raw log toggle.
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Piano Trainer",
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = Color(0xFFF0F2F5),
                    )
                    Text(
                        text = statusMessage,
                        style = MaterialTheme.typography.bodySmall,
                        color = if (connectedDevice != null) Color(0xFF7CD49B) else Color(0xFF9AA3B2),
                    )
                }

                Row(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    FilterChip(
                        selected = showRawLog,
                        onClick = { showRawLog = !showRawLog },
                        label = { Text("Raw MIDI") },
                    )

                    if (connectedDevice != null) {
                        OutlinedButton(onClick = { midiManager.disconnect() }) {
                            Text("Disconnect")
                        }
                    }

                    Button(
                        onClick = {
                            if (isScanning) {
                                midiManager.stopBleScan()
                            } else if (midiManager.hasBluetoothPermissions()) {
                                midiManager.startBleScan()
                            } else {
                                permissionLauncher.launch(bluetoothPermissions)
                            }
                        },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = Color(0xFF4F9CF9),
                            contentColor = Color(0xFF08101A),
                        ),
                    ) {
                        Text(if (isScanning) "Stop Scan" else "Scan BLE-MIDI")
                    }
                }
            }

            // Middle panel: device picker / active notes summary / optional raw MIDI debug log.
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                horizontalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                // Left card: Discovered BLE-MIDI devices & connected state
                Column(
                    modifier = Modifier
                        .weight(if (showRawLog) 0.45f else 1f)
                        .fillMaxSize()
                        .clip(RoundedCornerShape(16.dp))
                        .background(Color(0xFF161920))
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "MIDI Input",
                            style = MaterialTheme.typography.titleMedium,
                            color = Color(0xFFE6E8EC),
                        )
                        Text(
                            text = connectedDevice?.let { "${it.transport.name}: ${it.name}" } ?: "Not connected",
                            style = MaterialTheme.typography.labelMedium,
                            color = if (connectedDevice != null) Color(0xFF7CD49B) else Color(0xFF8C96A6),
                        )
                    }

                    if (discoveredDevices.isEmpty() && connectedDevice == null) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .weight(1f),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = "Plug in USB MIDI or tap \"Scan BLE-MIDI\" to connect your Roland FP-10.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = Color(0xFF8C96A6),
                            )
                        }
                    } else if (discoveredDevices.isNotEmpty()) {
                        LazyColumn(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            items(discoveredDevices, key = { it.id }) { device ->
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(12.dp))
                                        .background(
                                            if (device.isConnected) Color(0xFF1D3228) else Color(0xFF202530),
                                        )
                                        .clickable { midiManager.connectBleDevice(device.id) }
                                        .padding(horizontal = 14.dp, vertical = 12.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Column {
                                        Text(
                                            text = device.name,
                                            style = MaterialTheme.typography.bodyLarge,
                                            color = Color(0xFFF0F2F5),
                                        )
                                        Text(
                                            text = device.id,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = Color(0xFF8C96A6),
                                            fontFamily = FontFamily.Monospace,
                                        )
                                    }
                                    Text(
                                        text = if (device.isConnected) {
                                            "Connected"
                                        } else {
                                            device.rssi?.let { "${it} dBm" } ?: "Tap to connect"
                                        },
                                        style = MaterialTheme.typography.labelMedium,
                                        color = if (device.isConnected) Color(0xFF7CD49B) else Color(0xFF7CB7FF),
                                    )
                                }
                            }
                        }
                    }

                    // Active notes & sustain pedal readout
                    Row(
                        modifier = Modifier.fillMaxWidth(),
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
                        Spacer(modifier = Modifier.width(12.dp))
                        Column(
                            horizontalAlignment = Alignment.End,
                            modifier = Modifier.width(150.dp),
                        ) {
                            Text(
                                text = "Sustain (CC64): $sustainPedal",
                                style = MaterialTheme.typography.labelSmall,
                                color = Color(0xFF9AA3B2),
                            )
                            Spacer(modifier = Modifier.height(4.dp))
                            LinearProgressIndicator(
                                progress = { sustainPedal / 127f },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(6.dp)
                                    .clip(RoundedCornerShape(3.dp)),
                                color = Color(0xFF4F9CF9),
                                trackColor = Color(0xFF2A303C),
                            )
                        }
                    }
                }

                // Right card: Toggleable Raw MIDI debug log
                if (showRawLog) {
                    Column(
                        modifier = Modifier
                            .weight(0.55f)
                            .fillMaxSize()
                            .clip(RoundedCornerShape(16.dp))
                            .background(Color(0xFF12151B))
                            .padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = "Raw MIDI Log",
                                style = MaterialTheme.typography.titleSmall,
                                color = Color(0xFFE6E8EC),
                            )
                            Text(
                                text = "Clear",
                                style = MaterialTheme.typography.labelMedium,
                                color = Color(0xFF7CB7FF),
                                modifier = Modifier.clickable { midiManager.clearRawLog() },
                            )
                        }

                        LazyColumn(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            items(rawLog) { entry ->
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                ) {
                                    Text(
                                        text = entry.summary,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = Color(0xFFD6DAE2),
                                        fontFamily = FontFamily.Monospace,
                                    )
                                    Text(
                                        text = entry.hex,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = Color(0xFF6F7A8C),
                                        fontFamily = FontFamily.Monospace,
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // Bottom full-width 88-key visualizer
            PianoKeyboardView(
                activeNotes = activeNotes,
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp)),
            )
        }
    }
}
