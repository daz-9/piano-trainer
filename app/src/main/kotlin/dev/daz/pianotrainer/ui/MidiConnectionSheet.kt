package dev.daz.pianotrainer.ui

import android.Manifest
import android.bluetooth.BluetoothAdapter
import android.content.Intent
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
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Text
import androidx.compose.material3.rememberBottomSheetState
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

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MidiConnectionSheet(
    midiManager: MidiConnectionManager,
    onDismiss: () -> Unit,
) {
    val sheetState = rememberBottomSheetState(
        initialValue = SheetValue.Hidden,
        enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded),
    )
    val isScanning by midiManager.isScanning.collectAsState()
    val discoveredDevices by midiManager.discoveredBleDevices.collectAsState()
    val connectedDevice by midiManager.connectedDevice.collectAsState()
    val statusMessage by midiManager.statusMessage.collectAsState()
    val rawLog by midiManager.recentRawLog.collectAsState()

    var showAllBleDevices by remember { mutableStateOf(false) }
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

    val enableBtLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult(),
    ) {
        if (midiManager.isBluetoothEnabled() && midiManager.hasBluetoothPermissions()) {
            midiManager.startBleScan(filterByMidiService = !showAllBleDevices)
        }
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions(),
    ) { results ->
        if (results.values.all { it }) {
            if (midiManager.isBluetoothEnabled()) {
                midiManager.startBleScan(filterByMidiService = !showAllBleDevices)
            } else {
                enableBtLauncher.launch(Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE))
            }
        }
    }

    fun triggerScan() {
        when {
            !midiManager.hasBluetoothPermissions() -> permissionLauncher.launch(bluetoothPermissions)
            !midiManager.isBluetoothEnabled() ->
                enableBtLauncher.launch(Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE))
            else -> midiManager.startBleScan(filterByMidiService = !showAllBleDevices)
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
            // Header
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "MIDI Connections",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.SemiBold,
                        color = Color(0xFFF0F2F5),
                    )
                    Text(
                        text = statusMessage,
                        style = MaterialTheme.typography.bodySmall,
                        color = if (connectedDevice != null) Color(0xFF7CD49B) else Color(0xFF9AA3B2),
                    )
                }

                if (connectedDevice != null) {
                    OutlinedButton(onClick = { midiManager.disconnect() }) {
                        Text("Disconnect")
                    }
                }
            }

            // Active connection summary card
            if (connectedDevice != null) {
                val device = connectedDevice!!
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(Color(0xFF1B2E25))
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(10.dp)
                            .clip(CircleShape)
                            .background(Color(0xFF5BD187)),
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = device.name,
                            style = MaterialTheme.typography.bodyLarge,
                            fontWeight = FontWeight.Medium,
                            color = Color(0xFFF0F2F5),
                        )
                        Text(
                            text = "Connected via ${device.transport.name}",
                            style = MaterialTheme.typography.labelMedium,
                            color = Color(0xFF7CD49B),
                        )
                    }
                }
            }

            // Scan controls row
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Button(
                    onClick = {
                        if (isScanning) {
                            midiManager.stopBleScan()
                        } else {
                            triggerScan()
                        }
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = Color(0xFF4F9CF9),
                        contentColor = Color(0xFF08101A),
                    ),
                ) {
                    if (isScanning) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            strokeWidth = 2.dp,
                            color = Color(0xFF08101A),
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Stop Scan")
                    } else {
                        Text("Scan BLE-MIDI")
                    }
                }

                FilterChip(
                    selected = showAllBleDevices,
                    onClick = {
                        showAllBleDevices = !showAllBleDevices
                        if (isScanning) {
                            midiManager.startBleScan(filterByMidiService = !showAllBleDevices)
                        }
                    },
                    label = { Text("All BLE devices") },
                )

                FilterChip(
                    selected = showRawLog,
                    onClick = { showRawLog = !showRawLog },
                    label = { Text("Raw MIDI log") },
                )
            }

            // Discovered BLE devices list
            if (discoveredDevices.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(84.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(Color(0xFF12151B)),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = if (isScanning) {
                            "Searching for nearby MIDI keyboards…"
                        } else {
                            "Plug in USB MIDI or tap \"Scan BLE-MIDI\" to find your Roland FP-10."
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = Color(0xFF8C96A6),
                    )
                }
            } else {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 220.dp),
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
                                    device.rssi?.let { "${it} dBm" } ?: "Connect"
                                },
                                style = MaterialTheme.typography.labelMedium,
                                color = if (device.isConnected) Color(0xFF7CD49B) else Color(0xFF7CB7FF),
                            )
                        }
                    }
                }
            }

            // Optional Raw MIDI debug log inside the submenu
            if (showRawLog) {
                HorizontalDivider(color = Color(0xFF262B36))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "Raw MIDI Debug Log",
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
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 180.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(Color(0xFF0E1014))
                        .padding(12.dp),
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
}
