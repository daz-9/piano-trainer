package dev.daz.pianotrainer.midi

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanFilter
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.Context
import android.content.pm.PackageManager
import android.media.midi.MidiDevice
import android.media.midi.MidiDeviceInfo
import android.media.midi.MidiInputPort
import android.media.midi.MidiManager
import android.media.midi.MidiOutputPort
import android.media.midi.MidiReceiver
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.ParcelUuid
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.UUID

data class RawLogEntry(
    val timestampMs: Long,
    val summary: String,
    val hex: String,
)

class MidiConnectionManager(context: Context) {
    private val appContext = context.applicationContext
    private val mainHandler = Handler(Looper.getMainLooper())
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private val midiManager: MidiManager? =
        appContext.getSystemService(Context.MIDI_SERVICE) as? MidiManager
    private val bluetoothManager: BluetoothManager? =
        appContext.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
    private val bluetoothAdapter: BluetoothAdapter?
        get() = bluetoothManager?.adapter

    private val parser = MidiMessageParser()

    private val _isScanning = MutableStateFlow(false)
    val isScanning: StateFlow<Boolean> = _isScanning.asStateFlow()

    private val _discoveredBleDevices = MutableStateFlow<List<MidiDeviceDescriptor>>(emptyList())
    val discoveredBleDevices: StateFlow<List<MidiDeviceDescriptor>> = _discoveredBleDevices.asStateFlow()

    private val _connectedDevice = MutableStateFlow<MidiDeviceDescriptor?>(null)
    val connectedDevice: StateFlow<MidiDeviceDescriptor?> = _connectedDevice.asStateFlow()

    private val _canSendMidi = MutableStateFlow(false)
    val canSendMidi: StateFlow<Boolean> = _canSendMidi.asStateFlow()

    private val _activeNotes = MutableStateFlow<Map<Int, Int>>(emptyMap())
    val activeNotes: StateFlow<Map<Int, Int>> = _activeNotes.asStateFlow()

    private val _sustainPedal = MutableStateFlow(0)
    val sustainPedal: StateFlow<Int> = _sustainPedal.asStateFlow()

    private val _statusMessage = MutableStateFlow("No MIDI device connected")
    val statusMessage: StateFlow<String> = _statusMessage.asStateFlow()

    private val _recentRawLog = MutableStateFlow<List<RawLogEntry>>(emptyList())
    val recentRawLog: StateFlow<List<RawLogEntry>> = _recentRawLog.asStateFlow()

    private val _events = MutableSharedFlow<MidiEvent>(extraBufferCapacity = 128)
    val events: SharedFlow<MidiEvent> = _events.asSharedFlow()

    private val bleDevicesByAddress = LinkedHashMap<String, BluetoothDevice>()
    private var activeMidiDevice: MidiDevice? = null
    private var activeOutputPort: MidiOutputPort? = null
    private var activeInputPort: MidiInputPort? = null
    private var activeDeviceInfoId: Int? = null
    private var lastBleAddress: String? = null
    private var userRequestedDisconnect = false
    private var reconnectJob: Job? = null
    private var scanStopJob: Job? = null
    private var callbackRegistered = false

    private val midiReceiver = object : MidiReceiver() {
        override fun onSend(msg: ByteArray, offset: Int, count: Int, timestamp: Long) {
            if (count <= 0) return
            val hex = buildString(count * 3) {
                for (i in offset until (offset + count)) {
                    if (length > 0) append(' ')
                    append("%02X".format(msg[i].toInt() and 0xFF))
                }
            }
            val parsed = parser.parse(msg, offset, count, timestamp)
            if (parsed.isEmpty()) {
                // Skip flooding UI with Active Sensing (0xFE) / Clock (0xF8) alone.
                val onlyRealtime = (offset until (offset + count)).all {
                    (msg[it].toInt() and 0xFF) >= 0xF8
                }
                if (!onlyRealtime) {
                    appendLog("Sys/Other", hex)
                }
                return
            }

            parsed.forEach { event ->
                _events.tryEmit(event)
                when (event) {
                    is MidiEvent.NoteOn -> {
                        _activeNotes.update { current -> current + (event.note to event.velocity) }
                        appendLog(
                            "NoteOn ${MidiConstants.noteName(event.note)} vel=${event.velocity} ch=${event.channel + 1}",
                            hex,
                        )
                    }
                    is MidiEvent.NoteOff -> {
                        _activeNotes.update { current -> current - event.note }
                        appendLog(
                            "NoteOff ${MidiConstants.noteName(event.note)} ch=${event.channel + 1}",
                            hex,
                        )
                    }
                    is MidiEvent.ControlChange -> {
                        if (event.controller == MidiConstants.CC_SUSTAIN) {
                            _sustainPedal.value = event.value
                        }
                        val label = when (event.controller) {
                            MidiConstants.CC_SUSTAIN -> "Sustain"
                            MidiConstants.CC_SOSTENUTO -> "Sostenuto"
                            MidiConstants.CC_SOFT -> "Soft"
                            else -> "CC${event.controller}"
                        }
                        appendLog("$label=${event.value} ch=${event.channel + 1}", hex)
                    }
                    is MidiEvent.RawMessage -> {
                        appendLog("Raw ch=${event.channel + 1}", event.toHexString())
                    }
                }
            }
        }
    }

    private val deviceCallback = object : MidiManager.DeviceCallback() {
        override fun onDeviceAdded(device: MidiDeviceInfo) {
            if (device.type == MidiDeviceInfo.TYPE_USB && _connectedDevice.value == null) {
                openMidiDeviceInfo(device)
            }
        }

        override fun onDeviceRemoved(device: MidiDeviceInfo) {
            if (activeDeviceInfoId == device.id) {
                val droppedBleAddress = lastBleAddress
                val wasBle = _connectedDevice.value?.transport == MidiTransport.BLE
                closeActiveDevice()
                _statusMessage.value = "MIDI device disconnected"
                if (wasBle && !userRequestedDisconnect && droppedBleAddress != null) {
                    scheduleBleReconnect(droppedBleAddress)
                }
            }
        }
    }

    private val bleScanCallback = object : ScanCallback() {
        @SuppressLint("MissingPermission")
        override fun onScanResult(callbackType: Int, result: ScanResult) {
            if (!hasBluetoothScanPermission()) return
            val device = result.device ?: return
            val address = device.address ?: return
            bleDevicesByAddress[address] = device
            val name = safeDeviceName(device)
            val descriptor = MidiDeviceDescriptor(
                id = address,
                name = name,
                transport = MidiTransport.BLE,
                rssi = result.rssi,
                isConnected = _connectedDevice.value?.id == address,
            )
            _discoveredBleDevices.update { list ->
                val updated = list.filterNot { it.id == address } + descriptor
                updated.sortedByDescending { it.rssi ?: Int.MIN_VALUE }
            }
        }

        override fun onScanFailed(errorCode: Int) {
            _isScanning.value = false
            _statusMessage.value = "BLE scan failed (code $errorCode)"
        }
    }

    fun startMonitoringUsb() {
        val mm = midiManager ?: run {
            _statusMessage.value = "Android MIDI service unavailable on this device"
            return
        }
        if (!callbackRegistered) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                mm.registerDeviceCallback(
                    MidiManager.TRANSPORT_MIDI_BYTE_STREAM,
                    { r -> mainHandler.post(r) },
                    deviceCallback,
                )
            } else {
                @Suppress("DEPRECATION")
                mm.registerDeviceCallback(deviceCallback, mainHandler)
            }
            callbackRegistered = true
        }
        // Connect automatically if a USB MIDI device is already attached.
        if (_connectedDevice.value == null) {
            @Suppress("DEPRECATION")
            val existing = mm.devices.firstOrNull {
                it.type == MidiDeviceInfo.TYPE_USB && it.outputPortCount > 0
            }
            if (existing != null) {
                openMidiDeviceInfo(existing)
            }
        }
    }

    fun hasBluetoothPermissions(): Boolean =
        hasBluetoothScanPermission() && hasBluetoothConnectPermission()

    private fun hasBluetoothScanPermission(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            ContextCompat.checkSelfPermission(
                appContext,
                Manifest.permission.BLUETOOTH_SCAN,
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
    }

    private fun hasBluetoothConnectPermission(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            ContextCompat.checkSelfPermission(
                appContext,
                Manifest.permission.BLUETOOTH_CONNECT,
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
    }

    fun isBluetoothEnabled(): Boolean = bluetoothAdapter?.isEnabled == true

    @SuppressLint("MissingPermission")
    fun startBleScan(
        filterByMidiService: Boolean = true,
        timeoutMs: Long = 15_000L,
    ) {
        if (!hasBluetoothPermissions()) {
            _statusMessage.value = "Bluetooth permissions are required to scan for BLE-MIDI"
            return
        }
        val adapter = bluetoothAdapter
        if (adapter == null || !adapter.isEnabled) {
            _statusMessage.value = "Turn on Bluetooth to scan for your Roland FP-10"
            return
        }
        val scanner = adapter.bluetoothLeScanner
        if (scanner == null) {
            _statusMessage.value = "BLE scanner unavailable"
            return
        }

        stopBleScan()
        bleDevicesByAddress.clear()
        _discoveredBleDevices.value = emptyList()

        val filters = if (filterByMidiService) {
            listOf(
                ScanFilter.Builder()
                    .setServiceUuid(ParcelUuid(UUID.fromString(MidiConstants.BLE_MIDI_SERVICE_UUID)))
                    .build(),
            )
        } else {
            emptyList()
        }
        val settings = ScanSettings.Builder()
            .setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY)
            .build()

        scanner.startScan(filters, settings, bleScanCallback)
        _isScanning.value = true
        _statusMessage.value = if (filterByMidiService) {
            "Scanning for BLE-MIDI keyboards…"
        } else {
            "Scanning all nearby BLE devices…"
        }

        scanStopJob = scope.launch {
            delay(timeoutMs)
            stopBleScan()
            if (_connectedDevice.value == null && _discoveredBleDevices.value.isEmpty()) {
                _statusMessage.value = "No devices found. Wake your piano and try again."
            }
        }
    }

    @SuppressLint("MissingPermission")
    fun stopBleScan() {
        scanStopJob?.cancel()
        scanStopJob = null
        if (_isScanning.value && hasBluetoothScanPermission()) {
            runCatching { bluetoothAdapter?.bluetoothLeScanner?.stopScan(bleScanCallback) }
        }
        _isScanning.value = false
    }

    @SuppressLint("MissingPermission")
    fun connectBleDevice(address: String) {
        val mm = midiManager ?: return
        if (!hasBluetoothConnectPermission()) {
            _statusMessage.value = "Bluetooth Connect permission required"
            return
        }
        val btDevice = bleDevicesByAddress[address] ?: run {
            runCatching { bluetoothAdapter?.getRemoteDevice(address) }.getOrNull()
        } ?: run {
            _statusMessage.value = "Device not found: $address"
            return
        }

        stopBleScan()
        reconnectJob?.cancel()
        userRequestedDisconnect = false
        closeActiveDevice()

        val name = safeDeviceName(btDevice)
        _statusMessage.value = "Connecting to $name…"
        lastBleAddress = address

        mm.openBluetoothDevice(
            btDevice,
            { midiDevice ->
                if (midiDevice == null) {
                    _statusMessage.value = "Failed to open $name"
                    return@openBluetoothDevice
                }
                attachMidiDevice(
                    midiDevice = midiDevice,
                    id = address,
                    name = name,
                    transport = MidiTransport.BLE,
                )
            },
            mainHandler,
        )
    }

    fun openMidiDeviceInfo(info: MidiDeviceInfo) {
        val mm = midiManager ?: return
        val name = info.properties.getString(MidiDeviceInfo.PROPERTY_NAME)
            ?: info.properties.getString(MidiDeviceInfo.PROPERTY_PRODUCT)
            ?: "USB MIDI Device"
        val transport = when (info.type) {
            MidiDeviceInfo.TYPE_BLUETOOTH -> MidiTransport.BLE
            MidiDeviceInfo.TYPE_USB -> MidiTransport.USB
            else -> MidiTransport.OTHER
        }

        userRequestedDisconnect = false
        closeActiveDevice()
        _statusMessage.value = "Connecting to $name…"

        mm.openDevice(
            info,
            { midiDevice ->
                if (midiDevice == null) {
                    _statusMessage.value = "Failed to open $name"
                    return@openDevice
                }
                attachMidiDevice(
                    midiDevice = midiDevice,
                    id = "usb-${info.id}",
                    name = name,
                    transport = transport,
                )
            },
            mainHandler,
        )
    }

    private fun attachMidiDevice(
        midiDevice: MidiDevice,
        id: String,
        name: String,
        transport: MidiTransport,
    ) {
        val port = midiDevice.openOutputPort(0)
        if (port == null) {
            runCatching { midiDevice.close() }
            _statusMessage.value = "$name has no readable MIDI output port"
            return
        }
        parser.reset()
        port.connect(midiReceiver)
        activeMidiDevice = midiDevice
        activeOutputPort = port
        activeInputPort = if (midiDevice.info.inputPortCount > 0) {
            runCatching { midiDevice.openInputPort(0) }.getOrNull()
        } else {
            null
        }
        _canSendMidi.value = activeInputPort != null
        activeDeviceInfoId = midiDevice.info.id

        val descriptor = MidiDeviceDescriptor(
            id = id,
            name = name,
            transport = transport,
            isConnected = true,
        )
        _connectedDevice.value = descriptor
        _statusMessage.value = "Connected via ${transport.name}: $name"
        _discoveredBleDevices.update { list ->
            list.map { it.copy(isConnected = it.id == id) }
        }
    }

    fun disconnect() {
        userRequestedDisconnect = true
        reconnectJob?.cancel()
        reconnectJob = null
        closeActiveDevice()
        _statusMessage.value = "Disconnected"
        _discoveredBleDevices.update { list -> list.map { it.copy(isConnected = false) } }
    }

    fun sendNoteOn(pitch: Int, velocity: Int = 88, channel: Int = 0): Boolean {
        val port = activeInputPort ?: return false
        val bytes = byteArrayOf(
            (0x90 or (channel and 0x0F)).toByte(),
            pitch.coerceIn(0, 127).toByte(),
            velocity.coerceIn(1, 127).toByte(),
        )
        return runCatching { port.send(bytes, 0, bytes.size); true }.getOrDefault(false)
    }

    fun sendNoteOff(pitch: Int, channel: Int = 0): Boolean {
        val port = activeInputPort ?: return false
        val bytes = byteArrayOf(
            (0x80 or (channel and 0x0F)).toByte(),
            pitch.coerceIn(0, 127).toByte(),
            0,
        )
        return runCatching { port.send(bytes, 0, bytes.size); true }.getOrDefault(false)
    }

    fun sendAllNotesOff(channel: Int = 0) {
        val port = activeInputPort ?: return
        val status = (0xB0 or (channel and 0x0F)).toByte()
        // CC 123 (All Notes Off) + CC 64=0 (Sustain Off) so no notes hang on the FP-10.
        runCatching {
            port.send(byteArrayOf(status, 123, 0), 0, 3)
            port.send(byteArrayOf(status, 64, 0), 0, 3)
        }
    }

    fun clearRawLog() {
        _recentRawLog.value = emptyList()
    }

    private fun closeActiveDevice() {
        runCatching { activeOutputPort?.disconnect(midiReceiver) }
        runCatching { activeOutputPort?.close() }
        runCatching { activeInputPort?.close() }
        runCatching { activeMidiDevice?.close() }
        activeOutputPort = null
        activeInputPort = null
        activeMidiDevice = null
        activeDeviceInfoId = null
        _canSendMidi.value = false
        parser.reset()
        _connectedDevice.value = null
        _activeNotes.value = emptyMap()
        _sustainPedal.value = 0
    }

    private fun scheduleBleReconnect(address: String) {
        reconnectJob?.cancel()
        reconnectJob = scope.launch {
            for (attempt in 1..3) {
                if (userRequestedDisconnect || _connectedDevice.value != null) return@launch
                _statusMessage.value = "Reconnecting (attempt $attempt/3)…"
                delay(attempt * 1500L)
                if (userRequestedDisconnect || _connectedDevice.value != null) return@launch
                connectBleDevice(address)
                delay(2500L)
            }
        }
    }

    private fun appendLog(summary: String, hex: String) {
        val entry = RawLogEntry(
            timestampMs = System.currentTimeMillis(),
            summary = summary,
            hex = hex,
        )
        _recentRawLog.update { current ->
            (listOf(entry) + current).take(MAX_LOG_ENTRIES)
        }
    }

    @SuppressLint("MissingPermission")
    private fun safeDeviceName(device: BluetoothDevice): String {
        val name = if (hasBluetoothConnectPermission()) {
            runCatching { device.name }.getOrNull()
        } else {
            null
        }
        return name?.takeIf { it.isNotBlank() } ?: "BLE-MIDI (${device.address.takeLast(5)})"
    }

    fun release() {
        stopBleScan()
        disconnect()
        if (callbackRegistered) {
            runCatching { midiManager?.unregisterDeviceCallback(deviceCallback) }
            callbackRegistered = false
        }
        scope.cancel()
    }

    companion object {
        private const val MAX_LOG_ENTRIES = 60
    }
}
