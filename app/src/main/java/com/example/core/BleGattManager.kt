package com.example.core

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanFilter
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.ContextCompat
import com.example.data.DiagnosticSeverity
import com.example.data.DiagnosticSubsystem
import com.example.data.HealthRepository
import com.example.data.local.LocalBufferRepository
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.util.UUID

data class ScannedBleDevice(
    val name: String,
    val address: String,
    val maskedFingerprint: String,
    val rssi: Int,
    val isBonded: Boolean = false,
    val bondStateLabel: String = "UNPAIRED",
    val advertisedServiceUuids: List<String> = emptyList(),
    val manufacturerDataHex: List<String> = emptyList(),
    val txPowerLevel: Int? = null
)

data class DiscoveredCharacteristic(
    val serviceUuid: String,
    val uuid: String,
    val shortUuid: String,
    val label: String,
    val isStandardSig: Boolean,
    val propertiesText: String,
    val canRead: Boolean,
    val canNotify: Boolean,
    val canIndicate: Boolean,
    val canWrite: Boolean,
    val hasCccd: Boolean,
    val readStatus: String = "Not read yet",
    val byteLength: Int = 0,
    val sampleHex: String = "",
    val decodedHint: String = "",
    val descriptors: List<DiscoveredDescriptor> = emptyList()
)

data class DiscoveredService(
    val uuid: String,
    val shortUuid: String,
    val label: String,
    val isStandardSig: Boolean,
    val characteristics: List<DiscoveredCharacteristic>
)

data class ActiveCaptureState(
    val kind: String,
    val startedAtEpochMs: Long,
    val packetCount: Int,
    val byteCount: Int
)

sealed interface BleConnectionState {
    data object Idle : BleConnectionState
    data object Scanning : BleConnectionState
    data class Connecting(val label: String) : BleConnectionState
    data class Probing(val label: String) : BleConnectionState
    data class Connected(
        val label: String,
        val fingerprint: String,
        val mtu: Int,
        val address: String = "",
        val bondStateLabel: String = "UNPAIRED"
    ) : BleConnectionState
    data class Error(val message: String) : BleConnectionState
}

/**
 * Open, read-only-first Bluetooth LE GATT client, targeted device filter, pairing helper,
 * and full diagnostic probe runner.
 * All E910 GATT and ECG capabilities remain strictly TO BE DISCOVERED, NOT CONFIRMED.
 */
class BleGattManager(
    context: Context,
    private val localBuffer: LocalBufferRepository
) {
    private val appContext = context.applicationContext
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val bluetoothManager: BluetoothManager? =
        appContext.getSystemService(BluetoothManager::class.java)
    private val bluetoothAdapter: BluetoothAdapter?
        get() = bluetoothManager?.adapter

    private val _connectionState = MutableStateFlow<BleConnectionState>(BleConnectionState.Idle)
    val connectionState: StateFlow<BleConnectionState> = _connectionState.asStateFlow()

    private val rawScannedMap = LinkedHashMap<String, ScannedBleDevice>()
    private val _allScannedDevices = MutableStateFlow<List<ScannedBleDevice>>(emptyList())
    val allScannedDevices: StateFlow<List<ScannedBleDevice>> = _allScannedDevices.asStateFlow()

    private val _scannedDevices = MutableStateFlow<List<ScannedBleDevice>>(emptyList())
    val scannedDevices: StateFlow<List<ScannedBleDevice>> = _scannedDevices.asStateFlow()

    private val _bondedDevices = MutableStateFlow<List<ScannedBleDevice>>(emptyList())
    val bondedDevices: StateFlow<List<ScannedBleDevice>> = _bondedDevices.asStateFlow()

    private val _scanFilterMode = MutableStateFlow(BleScanFilterMode.TARGET_MAC)
    val scanFilterMode: StateFlow<BleScanFilterMode> = _scanFilterMode.asStateFlow()

    private val _targetMacFilter = MutableStateFlow(BleFilterHelper.DEFAULT_TARGET_MAC)
    val targetMacFilter: StateFlow<String> = _targetMacFilter.asStateFlow()

    private val _bondStatusMessage = MutableStateFlow<String?>(null)
    val bondStatusMessage: StateFlow<String?> = _bondStatusMessage.asStateFlow()

    private val _discoveredServices = MutableStateFlow<List<DiscoveredService>>(emptyList())
    val discoveredServices: StateFlow<List<DiscoveredService>> = _discoveredServices.asStateFlow()

    private val _activeCapture = MutableStateFlow<ActiveCaptureState?>(null)
    val activeCapture: StateFlow<ActiveCaptureState?> = _activeCapture.asStateFlow()

    private val _probeProgress = MutableStateFlow<FullProbeProgress?>(null)
    val probeProgress: StateFlow<FullProbeProgress?> = _probeProgress.asStateFlow()

    private val _lastProbeReport = MutableStateFlow<FullProbeReport?>(null)
    val lastProbeReport: StateFlow<FullProbeReport?> = _lastProbeReport.asStateFlow()

    @Volatile private var activeGatt: BluetoothGatt? = null
    @Volatile private var activeDevice: BluetoothDevice? = null
    @Volatile private var activeDeviceName: String = "BLE Device"
    @Volatile private var activeDeviceAddress: String = ""
    @Volatile private var activeAdvServiceUuids: List<String> = emptyList()
    @Volatile private var activeAdvMfgHex: List<String> = emptyList()
    @Volatile private var negotiatedMtu: Int = 23
    @Volatile private var currentFingerprint: String = "BLE-XXXX"
    private val captureLock = Any()
    private var captureBuffer = ByteArrayOutputStream()
    @Volatile private var currentScanCallback: ScanCallback? = null

    @Volatile private var servicesDeferred: CompletableDeferred<Int>? = null
    @Volatile private var mtuDeferred: CompletableDeferred<Pair<Int, Int>>? = null
    @Volatile private var rssiDeferred: CompletableDeferred<Pair<Int, Int>>? = null
    @Volatile private var phyDeferred: CompletableDeferred<Pair<Int, Int>>? = null
    @Volatile private var readDeferred: CompletableDeferred<Pair<Int, ByteArray>>? = null
    @Volatile private var descReadDeferred: CompletableDeferred<Pair<Int, ByteArray>>? = null
    @Volatile private var writeDeferred: CompletableDeferred<Int>? = null

    // Per-char passive notification tracking during full diagnostic probe
    private val probeListenLock = Any()
    @Volatile private var probeListeningCharUuid: String? = null
    private var probePackets = mutableListOf<Pair<Long, ByteArray>>()
    private var probeAllRawBytes = ByteArrayOutputStream()

    private var bondReceiverRegistered = false
    private val bondReceiver = object : BroadcastReceiver() {
        @SuppressLint("MissingPermission")
        override fun onReceive(context: Context, intent: Intent) {
            if (intent.action != BluetoothDevice.ACTION_BOND_STATE_CHANGED) return
            val device: BluetoothDevice? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE, BluetoothDevice::class.java)
            } else {
                @Suppress("DEPRECATION")
                intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE)
            }
            val newState = intent.getIntExtra(BluetoothDevice.EXTRA_BOND_STATE, BluetoothDevice.ERROR)
            val prevState = intent.getIntExtra(BluetoothDevice.EXTRA_PREVIOUS_BOND_STATE, BluetoothDevice.ERROR)
            val addr = device?.address ?: return
            val label = GattCatalog.bondStateLabel(newState)
            val fp = RawChunker.maskDeviceFingerprint(addr, deviceAlias(runCatching { device.name }.getOrNull().orEmpty(), addr))
            _bondStatusMessage.value = "$fp pairing state: $label"
            refreshBondedDevices()
            rawScannedMap[addr]?.let { existing ->
                rawScannedMap[addr] = existing.copy(
                    isBonded = newState == BluetoothDevice.BOND_BONDED,
                    bondStateLabel = label
                )
                recomputeFilteredDevices()
            }
            val cur = _connectionState.value
            if (cur is BleConnectionState.Connected && cur.address.equals(addr, ignoreCase = true)) {
                _connectionState.value = cur.copy(bondStateLabel = label)
            }
            scope.launch {
                localBuffer.logEvent(
                    severity = if (newState == BluetoothDevice.BOND_BONDED) DiagnosticSeverity.INFO else DiagnosticSeverity.WARN,
                    subsystem = DiagnosticSubsystem.BLE,
                    eventCode = "BOND_STATE",
                    message = "Bond state changed ${GattCatalog.bondStateLabel(prevState)} -> $label for $fp",
                    deviceFingerprint = fp
                )
            }
        }
    }

    init {
        ensureBondReceiverRegistered()
        if (hasBlePermissions()) {
            refreshBondedDevices()
        }
    }

    private fun ensureBondReceiverRegistered() {
        if (bondReceiverRegistered) return
        runCatching {
            ContextCompat.registerReceiver(
                appContext,
                bondReceiver,
                IntentFilter(BluetoothDevice.ACTION_BOND_STATE_CHANGED),
                ContextCompat.RECEIVER_NOT_EXPORTED
            )
            bondReceiverRegistered = true
        }
    }

    fun hasBlePermissions(): Boolean = requiredPermissions().all {
        ContextCompat.checkSelfPermission(appContext, it) == PackageManager.PERMISSION_GRANTED
    }

    fun isBluetoothEnabled(): Boolean = runCatching { bluetoothAdapter?.isEnabled == true }.getOrDefault(false)

    fun clearBondStatusMessage() {
        _bondStatusMessage.value = null
    }

    fun setScanFilterMode(mode: BleScanFilterMode) {
        _scanFilterMode.value = mode
        recomputeFilteredDevices()
    }

    fun setTargetMacFilter(mac: String) {
        _targetMacFilter.value = mac.trim().uppercase()
        recomputeFilteredDevices()
    }

    private fun recomputeFilteredDevices() {
        val all = BleFilterHelper.sortDevices(rawScannedMap.values.toList(), _targetMacFilter.value)
        _allScannedDevices.value = all
        val mode = _scanFilterMode.value
        val target = _targetMacFilter.value
        _scannedDevices.value = all.filter {
            BleFilterHelper.matchesFilter(it, mode, target)
        }
    }

    @SuppressLint("MissingPermission")
    fun refreshBondedDevices() {
        if (!hasBlePermissions()) return
        val list = runCatching { bluetoothAdapter?.bondedDevices.orEmpty() }.getOrDefault(emptySet())
            .mapNotNull { dev ->
                val addr = dev.address ?: return@mapNotNull null
                val name = runCatching { dev.name }.getOrNull().orEmpty().ifBlank { "Paired Device" }
                ScannedBleDevice(
                    name = name,
                    address = addr,
                    maskedFingerprint = RawChunker.maskDeviceFingerprint(addr, deviceAlias(name, addr)),
                    rssi = 0,
                    isBonded = true,
                    bondStateLabel = "BONDED"
                )
            }
        _bondedDevices.value = BleFilterHelper.sortDevices(list, _targetMacFilter.value)
    }

    @SuppressLint("MissingPermission")
    fun pairDevice(address: String): Result<String> {
        if (!hasBlePermissions()) return Result.failure(IllegalStateException("Bluetooth permission required."))
        val normalized = BleFilterHelper.normalizeMac(address)
        if (!BleFilterHelper.isValidMac(normalized)) {
            return Result.failure(IllegalArgumentException("Enter a valid MAC address (e.g. 21:BE:96:99:46:B4)."))
        }
        val dev = runCatching { bluetoothAdapter?.getRemoteDevice(normalized) }.getOrNull()
            ?: return Result.failure(IllegalStateException("Bluetooth adapter unavailable."))
        return when (runCatching { dev.bondState }.getOrDefault(BluetoothDevice.BOND_NONE)) {
            BluetoothDevice.BOND_BONDED -> {
                _bondStatusMessage.value = "Already paired with ${deviceAlias(runCatching { dev.name }.getOrNull().orEmpty(), normalized)}"
                refreshBondedDevices()
                Result.success("Already paired")
            }
            BluetoothDevice.BOND_BONDING -> {
                _bondStatusMessage.value = "Pairing already in progress…"
                Result.success("Pairing in progress")
            }
            else -> {
                val started = runCatching { dev.createBond() }.getOrDefault(false)
                if (started) {
                    _bondStatusMessage.value = "Pairing request sent — confirm on phone/band."
                    Result.success("Pairing started")
                } else {
                    _bondStatusMessage.value = "Android declined createBond(). Keep the band awake and retry."
                    Result.failure(IllegalStateException("Could not start pairing."))
                }
            }
        }
    }

    @SuppressLint("MissingPermission")
    fun startScan(durationMs: Long = 15_000L) {
        if (!hasBlePermissions()) {
            _connectionState.value = BleConnectionState.Error("Bluetooth permission required.")
            return
        }
        refreshBondedDevices()
        val scanner = bluetoothAdapter?.bluetoothLeScanner
        if (scanner == null || !isBluetoothEnabled()) {
            _connectionState.value = BleConnectionState.Error("Turn on Bluetooth to scan for devices.")
            return
        }
        stopScan()
        rawScannedMap.clear()
        recomputeFilteredDevices()
        _connectionState.value = BleConnectionState.Scanning

        val target = BleFilterHelper.normalizeMac(_targetMacFilter.value)
        val filters: List<ScanFilter>? = if (
            _scanFilterMode.value == BleScanFilterMode.TARGET_MAC && BleFilterHelper.isValidMac(target)
        ) {
            listOf(ScanFilter.Builder().setDeviceAddress(target).build())
        } else {
            null
        }

        val callback = object : ScanCallback() {
            override fun onScanResult(callbackType: Int, result: ScanResult) {
                val device = result.device ?: return
                val addr = device.address ?: return
                val rec = result.scanRecord
                val name = runCatching { rec?.deviceName ?: device.name }.getOrNull().orEmpty()
                    .ifBlank { "Unnamed BLE Device" }
                val bonded = runCatching { device.bondState == BluetoothDevice.BOND_BONDED }.getOrDefault(false)
                val bondLbl = GattCatalog.bondStateLabel(runCatching { device.bondState }.getOrDefault(10))
                val advUuids = rec?.serviceUuids.orEmpty().map { it.uuid.toString() }
                val mfgList = mutableListOf<String>()
                rec?.manufacturerSpecificData?.let { sparse ->
                    for (i in 0 until sparse.size()) {
                        val key = sparse.keyAt(i)
                        val bytes = sparse.valueAt(i) ?: continue
                        mfgList.add(BleFilterHelper.formatManufacturerDataHex(key, bytes))
                    }
                }
                val txPower = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && result.txPower != ScanResult.TX_POWER_NOT_PRESENT) {
                    result.txPower
                } else {
                    rec?.txPowerLevel?.takeIf { it != Int.MIN_VALUE }
                }
                val alias = deviceAlias(name, addr)
                rawScannedMap[addr] = ScannedBleDevice(
                    name = name,
                    address = addr,
                    maskedFingerprint = RawChunker.maskDeviceFingerprint(addr, alias),
                    rssi = result.rssi,
                    isBonded = bonded,
                    bondStateLabel = bondLbl,
                    advertisedServiceUuids = advUuids,
                    manufacturerDataHex = mfgList,
                    txPowerLevel = txPower
                )
                recomputeFilteredDevices()
            }

            override fun onScanFailed(errorCode: Int) {
                _connectionState.value = BleConnectionState.Error("BLE scan failed (code $errorCode).")
                scope.launch {
                    localBuffer.logEvent(
                        severity = DiagnosticSeverity.ERROR,
                        subsystem = DiagnosticSubsystem.BLE,
                        eventCode = "SCAN_FAILED",
                        message = "Bluetooth LE scan failed with errorCode=$errorCode",
                        errorCode = errorCode.toString()
                    )
                }
            }
        }
        currentScanCallback = callback
        val settings = ScanSettings.Builder()
            .setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY)
            .build()
        runCatching { scanner.startScan(filters, settings, callback) }
            .onSuccess {
                scope.launch {
                    localBuffer.logEvent(
                        severity = DiagnosticSeverity.INFO,
                        subsystem = DiagnosticSubsystem.BLE,
                        eventCode = "SCAN_START",
                        message = "Started BLE scan (mode=${_scanFilterMode.value.name}, hwFilter=${filters != null}, window=${durationMs / 1000}s)."
                    )
                    delay(durationMs)
                    if (_connectionState.value is BleConnectionState.Scanning) {
                        stopScan()
                        _connectionState.value = BleConnectionState.Idle
                        localBuffer.logEvent(
                            severity = DiagnosticSeverity.INFO,
                            subsystem = DiagnosticSubsystem.BLE,
                            eventCode = "SCAN_STOP",
                            message = "Scan finished; saw ${_allScannedDevices.value.size} total, ${_scannedDevices.value.size} matching filter."
                        )
                    }
                }
            }
            .onFailure { e ->
                _connectionState.value = BleConnectionState.Error("Unable to start scan: ${e.message}")
            }
    }

    @SuppressLint("MissingPermission")
    fun stopScan() {
        val cb = currentScanCallback ?: return
        currentScanCallback = null
        if (hasBlePermissions()) {
            runCatching { bluetoothAdapter?.bluetoothLeScanner?.stopScan(cb) }
        }
    }

    fun connectByMac(address: String, displayName: String = "E910 Band") {
        val normalized = BleFilterHelper.normalizeMac(address)
        if (!BleFilterHelper.isValidMac(normalized)) {
            _connectionState.value = BleConnectionState.Error("Invalid MAC format. Use AA:BB:CC:DD:EE:FF.")
            return
        }
        val known = rawScannedMap[normalized] ?: _bondedDevices.value.firstOrNull { it.address.equals(normalized, ignoreCase = true) }
        val resolvedName = known?.name?.takeIf { it.isNotBlank() && it != "Unnamed BLE Device" } ?: displayName
        connectAndProbeReadOnly(normalized, resolvedName)
    }

    @SuppressLint("MissingPermission")
    fun connectAndProbeReadOnly(address: String, displayName: String) {
        if (!hasBlePermissions()) {
            _connectionState.value = BleConnectionState.Error("Bluetooth permission required.")
            return
        }
        val normalized = BleFilterHelper.normalizeMac(address)
        if (!BleFilterHelper.isValidMac(normalized)) {
            _connectionState.value = BleConnectionState.Error("Invalid Bluetooth device address.")
            return
        }
        stopScan()
        disconnect()

        val scanned = rawScannedMap[normalized]
        activeAdvServiceUuids = scanned?.advertisedServiceUuids.orEmpty()
        activeAdvMfgHex = scanned?.manufacturerDataHex.orEmpty()
        activeDeviceName = displayName
        activeDeviceAddress = normalized
        currentFingerprint = RawChunker.maskDeviceFingerprint(normalized, deviceAlias(displayName, normalized))
        _connectionState.value = BleConnectionState.Connecting(displayName)

        scope.launch {
            localBuffer.setCursor(LocalBufferRepository.CURSOR_BLE_ADDRESS, normalized)
            localBuffer.setCursor(LocalBufferRepository.CURSOR_BLE_NAME, displayName)
            val connectStartMs = System.currentTimeMillis()
            localBuffer.logEvent(
                severity = DiagnosticSeverity.INFO,
                subsystem = DiagnosticSubsystem.BLE,
                eventCode = "CONNECT_START",
                message = "Initiating read-only GATT connection to $currentFingerprint",
                deviceFingerprint = currentFingerprint
            )

            val device = runCatching { bluetoothAdapter?.getRemoteDevice(normalized) }.getOrNull()
            if (device == null) {
                _connectionState.value = BleConnectionState.Error("Invalid Bluetooth device address.")
                return@launch
            }
            activeDevice = device

            val connectDeferred = CompletableDeferred<Int>()
            val callback = createGattCallback(connectDeferred)
            activeGatt = device.connectGatt(appContext, false, callback, BluetoothDevice.TRANSPORT_LE)
            var connStatus = withTimeoutOrNull(14_000L) { connectDeferred.await() } ?: -1

            // One clean retry on common transient Android GATT_ERROR (133)
            if (connStatus == 133) {
                localBuffer.logEvent(
                    severity = DiagnosticSeverity.WARN,
                    subsystem = DiagnosticSubsystem.BLE,
                    eventCode = "CONNECT_RETRY_133",
                    message = "GATT 133 encountered; retrying connection once after short backoff.",
                    errorCode = "GATT_ERROR (133)",
                    deviceFingerprint = currentFingerprint
                )
                runCatching { activeGatt?.close() }
                delay(600L)
                val retryDeferred = CompletableDeferred<Int>()
                activeGatt = device.connectGatt(appContext, false, createGattCallback(retryDeferred), BluetoothDevice.TRANSPORT_LE)
                connStatus = withTimeoutOrNull(14_000L) { retryDeferred.await() } ?: -1
            }

            if (connStatus != BluetoothGatt.GATT_SUCCESS) {
                val label = if (connStatus == -1) "TIMEOUT" else GattCatalog.gattStatusLabel(connStatus)
                _connectionState.value = BleConnectionState.Error("BLE connection failed: $label")
                localBuffer.logEvent(
                    severity = DiagnosticSeverity.ERROR,
                    subsystem = DiagnosticSubsystem.BLE,
                    eventCode = "CONNECT_FAILED",
                    message = "GATT connection failed ($label) — ensure band is awake and not connected to another app.",
                    durationMs = System.currentTimeMillis() - connectStartMs,
                    errorCode = label,
                    deviceFingerprint = currentFingerprint
                )
                disconnect()
                return@launch
            }

            val gatt = activeGatt ?: return@launch
            _connectionState.value = BleConnectionState.Probing(displayName)

            mtuDeferred = CompletableDeferred()
            if (gatt.requestMtu(247)) {
                val mtuResult = withTimeoutOrNull(3_000L) { mtuDeferred?.await() }
                if (activeGatt !== gatt) return@launch
                if (mtuResult != null && mtuResult.second == BluetoothGatt.GATT_SUCCESS) {
                    negotiatedMtu = mtuResult.first
                }
            }

            servicesDeferred = CompletableDeferred()
            val started = gatt.discoverServices()
            val discStatus = if (started) withTimeoutOrNull(8_000L) { servicesDeferred?.await() } ?: -1 else -2
            if (activeGatt !== gatt) return@launch
            if (discStatus != BluetoothGatt.GATT_SUCCESS) {
                val label = GattCatalog.gattStatusLabel(discStatus)
                _connectionState.value = BleConnectionState.Error("Service discovery failed: $label")
                return@launch
            }

            val servicesOut = readAllServicesAndDescriptors(gatt, readDescriptors = true) ?: return@launch
            _discoveredServices.value = servicesOut
            val bondLbl = GattCatalog.bondStateLabel(runCatching { device.bondState }.getOrDefault(10))
            _connectionState.value = BleConnectionState.Connected(
                label = displayName,
                fingerprint = currentFingerprint,
                mtu = negotiatedMtu,
                address = normalized,
                bondStateLabel = bondLbl
            )
            saveSnapshotAndLog(servicesOut, connectStartMs, "GATT_PROBE_DONE")
        }
    }

    /**
     * Full read-only diagnostic test battery on the currently connected BLE device.
     * Probes radio/PHY/RSSI/MTU, every service/characteristic/descriptor, capability matrix,
     * and runs a passive CCCD notify/indicate listen window without sending vendor writes.
     */
    @SuppressLint("MissingPermission")
    suspend fun runFullDiagnosticProbe(listenWindowSec: Int = 10): Result<FullProbeReport> {
        val gatt = activeGatt ?: return Result.failure(IllegalStateException("Connect to a BLE device first."))
        val device = activeDevice
        val startedMs = System.currentTimeMillis()
        val steps = mutableListOf<DiagnosticTestStep>()
        val totalSteps = 6

        fun progress(idx: Int, label: String) {
            _probeProgress.value = FullProbeProgress(idx, totalSteps, label)
        }

        return try {
            // Step 1: Radio / Bond / RSSI / PHY baseline
            progress(1, "Checking bond, RSSI, PHY & MTU…")
            val s1Start = System.currentTimeMillis()
            val bondLbl = GattCatalog.bondStateLabel(runCatching { device?.bondState ?: 10 }.getOrDefault(10))
            val devTypeLbl = GattCatalog.deviceTypeLabel(runCatching { device?.type ?: 0 }.getOrDefault(0))
            rssiDeferred = CompletableDeferred()
            val rssiRes = if (runCatching { gatt.readRemoteRssi() }.getOrDefault(false)) {
                withTimeoutOrNull(2_500L) { rssiDeferred?.await() }
            } else null
            val rssiDbm = rssiRes?.takeIf { it.second == BluetoothGatt.GATT_SUCCESS }?.first

            var txPhyLbl = "Unavailable"
            var rxPhyLbl = "Unavailable"
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                phyDeferred = CompletableDeferred()
                runCatching { gatt.readPhy() }
                val phyRes = withTimeoutOrNull(2_000L) { phyDeferred?.await() }
                if (phyRes != null) {
                    txPhyLbl = GattCatalog.phyLabel(phyRes.first)
                    rxPhyLbl = GattCatalog.phyLabel(phyRes.second)
                }
            }

            mtuDeferred = CompletableDeferred()
            if (runCatching { gatt.requestMtu(512) }.getOrDefault(false)) {
                val mtuRes = withTimeoutOrNull(2_500L) { mtuDeferred?.await() }
                if (mtuRes != null && mtuRes.second == BluetoothGatt.GATT_SUCCESS) {
                    negotiatedMtu = mtuRes.first
                }
            }
            steps.add(
                DiagnosticTestStep(
                    id = "radio_baseline",
                    title = "Radio, Bond, PHY & MTU",
                    status = if (rssiDbm != null) ProbeStepStatus.PASS else ProbeStepStatus.WARN,
                    durationMs = System.currentTimeMillis() - s1Start,
                    detail = "Bond=$bondLbl, Type=$devTypeLbl, RSSI=${rssiDbm ?: "N/A"} dBm, MTU=$negotiatedMtu, PHY=$txPhyLbl/$rxPhyLbl"
                )
            )

            // Step 2: Fresh GATT service discovery
            progress(2, "Discovering GATT services…")
            val s2Start = System.currentTimeMillis()
            servicesDeferred = CompletableDeferred()
            val discOk = runCatching { gatt.discoverServices() }.getOrDefault(false)
            val discStatus = if (discOk) withTimeoutOrNull(8_000L) { servicesDeferred?.await() } ?: -1 else -2
            steps.add(
                DiagnosticTestStep(
                    id = "gatt_discovery",
                    title = "Service Discovery",
                    status = if (discStatus == 0) ProbeStepStatus.PASS else ProbeStepStatus.FAIL,
                    durationMs = System.currentTimeMillis() - s2Start,
                    detail = "discoverServices -> ${GattCatalog.gattStatusLabel(discStatus)}, found ${gatt.services.size} service(s)."
                )
            )

            // Step 3: Read ALL characteristics and ALL descriptors
            progress(3, "Reading characteristics & descriptors…")
            val s3Start = System.currentTimeMillis()
            val services = readAllServicesAndDescriptors(gatt, readDescriptors = true)
                ?: return Result.failure(IllegalStateException("Disconnected during probe."))
            _discoveredServices.value = services
            val allChars = services.flatMap { it.characteristics }
            val allDescs = allChars.flatMap { it.descriptors }
            val readable = allChars.count { it.canRead }
            val readOk = allChars.count { it.readStatus.startsWith("GATT_SUCCESS") }
            val authErrCount = allChars.count {
                it.readStatus.contains("AUTHENTICATION") || it.readStatus.contains("ENCRYPTION")
            }
            steps.add(
                DiagnosticTestStep(
                    id = "read_all",
                    title = "Characteristic & Descriptor Reads",
                    status = when {
                        authErrCount > 0 -> ProbeStepStatus.WARN
                        readOk > 0 || readable == 0 -> ProbeStepStatus.PASS
                        else -> ProbeStepStatus.WARN
                    },
                    durationMs = System.currentTimeMillis() - s3Start,
                    detail = "Read $readOk/$readable readable char(s), ${allDescs.size} descriptor(s)" +
                        if (authErrCount > 0) " ($authErrCount require pairing/encryption!)." else "."
                )
            )

            // Step 4: Capability matrix evaluation
            progress(4, "Evaluating sensor & SIG capability matrix…")
            val s4Start = System.currentTimeMillis()
            val capabilities = BleCapabilityAnalyzer.buildCapabilityMatrix(services)
            val sigHits = capabilities.count { it.statusLabel == "EXPOSED (SIG)" }
            steps.add(
                DiagnosticTestStep(
                    id = "capability_matrix",
                    title = "Capability Matrix Analysis",
                    status = ProbeStepStatus.INFO,
                    durationMs = System.currentTimeMillis() - s4Start,
                    detail = "$sigHits standard SIG service(s) exposed; vendor/ECG capabilities remain TO BE DISCOVERED."
                )
            )

            // Step 5: Passive CCCD Notification / Indication listen window
            val notifTargets = allChars.filter { (it.canNotify || it.canIndicate) && it.hasCccd }
            val notifResults = mutableListOf<NotificationProbeResult>()
            val s5Start = System.currentTimeMillis()
            synchronized(probeListenLock) { probeAllRawBytes = ByteArrayOutputStream() }

            if (notifTargets.isEmpty() || listenWindowSec <= 0) {
                steps.add(
                    DiagnosticTestStep(
                        id = "notify_probe",
                        title = "Passive Notification Stream Probe",
                        status = ProbeStepStatus.SKIPPED,
                        durationMs = 0L,
                        detail = if (notifTargets.isEmpty()) "No characteristics with CCCD + notify/indicate found." else "Listen window skipped."
                    )
                )
            } else {
                val perCharMs = ((listenWindowSec.coerceIn(3, 30) * 1000L) / notifTargets.size).coerceIn(1_500L, 4_000L)
                for ((idx, ch) in notifTargets.withIndex()) {
                    if (activeGatt !== gatt) break
                    progress(5, "Listening notify ${idx + 1}/${notifTargets.size}: ${ch.shortUuid}…")
                    val mode = if (!ch.canNotify && ch.canIndicate) "INDICATE" else "NOTIFY"
                    val svcObj = gatt.getService(UUID.fromString(ch.serviceUuid)) ?: continue
                    val chObj = svcObj.getCharacteristic(UUID.fromString(ch.uuid)) ?: continue
                    val cccd = chObj.getDescriptor(UUID.fromString(GattCatalog.CCCD_UUID)) ?: continue
                    val enableVal = if (mode == "INDICATE") {
                        BluetoothGattDescriptor.ENABLE_INDICATION_VALUE
                    } else {
                        BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE
                    }

                    synchronized(probeListenLock) {
                        probeListeningCharUuid = ch.uuid
                        probePackets = mutableListOf()
                    }
                    runCatching { gatt.setCharacteristicNotification(chObj, true) }
                    writeDeferred = CompletableDeferred()
                    val writeOk = writeDescriptorCompat(gatt, cccd, enableVal)
                    val cccdStatus = if (writeOk) withTimeoutOrNull(2_500L) { writeDeferred?.await() } ?: -1 else -2
                    if (cccdStatus == BluetoothGatt.GATT_SUCCESS) {
                        delay(perCharMs)
                    }
                    // Clean unsubscribe
                    writeDeferred = CompletableDeferred()
                    runCatching { writeDescriptorCompat(gatt, cccd, BluetoothGattDescriptor.DISABLE_NOTIFICATION_VALUE) }
                    withTimeoutOrNull(1_000L) { writeDeferred?.await() }
                    runCatching { gatt.setCharacteristicNotification(chObj, false) }

                    val captured: List<Pair<Long, ByteArray>>
                    synchronized(probeListenLock) {
                        probeListeningCharUuid = null
                        captured = probePackets.toList()
                        probePackets = mutableListOf()
                    }
                    val totalB = captured.sumOf { it.second.size }
                    val minB = captured.minOfOrNull { it.second.size } ?: 0
                    val maxB = captured.maxOfOrNull { it.second.size } ?: 0
                    val avgInterval = if (captured.size >= 2) {
                        val span = (captured.last().first - captured.first().first).coerceAtLeast(0L)
                        span / (captured.size - 1)
                    } else 0L

                    notifResults.add(
                        NotificationProbeResult(
                            serviceUuid = ch.serviceUuid,
                            charUuid = ch.uuid,
                            shortUuid = ch.shortUuid,
                            label = ch.label,
                            mode = mode,
                            cccdWriteStatus = GattCatalog.gattStatusLabel(cccdStatus),
                            packetsReceived = captured.size,
                            bytesReceived = totalB,
                            minPacketBytes = minB,
                            maxPacketBytes = maxB,
                            avgIntervalMs = avgInterval,
                            sampleHexFrames = captured.take(5).map { RawChunker.toHex(it.second, maxBytes = 24) }
                        )
                    )
                }
                val totalPkts = notifResults.sumOf { it.packetsReceived }
                steps.add(
                    DiagnosticTestStep(
                        id = "notify_probe",
                        title = "Passive Notification Stream Probe",
                        status = if (totalPkts > 0) ProbeStepStatus.PASS else ProbeStepStatus.INFO,
                        durationMs = System.currentTimeMillis() - s5Start,
                        detail = "Probed ${notifResults.size} CCCD channel(s); received $totalPkts passive packet(s)."
                    )
                )
            }

            // Step 6: Archive raw bytes & persist diagnostic report
            progress(6, "Archiving report & raw bytes…")
            val rawBytes = synchronized(probeListenLock) {
                probeAllRawBytes.toByteArray().also { probeAllRawBytes = ByteArrayOutputStream() }
            }
            val endedMs = System.currentTimeMillis()
            val archivedId = if (rawBytes.isNotEmpty()) {
                localBuffer.archiveRawBytes(
                    sourcePipeline = "BLE_FULL_PROBE",
                    captureKind = "PROBE_PASSIVE_RX",
                    deviceFingerprint = currentFingerprint,
                    bytes = rawBytes,
                    parserVersion = "probe_v1",
                    startedAtEpochMs = startedMs,
                    endedAtEpochMs = endedMs,
                    timezoneOffset = HealthRepository.currentTimezoneOffset(),
                    unvalidated = true
                ).captureId
            } else null

            steps.add(
                DiagnosticTestStep(
                    id = "archive_export",
                    title = "Raw Archive & Report Generation",
                    status = ProbeStepStatus.PASS,
                    durationMs = 0L,
                    detail = if (archivedId != null) {
                        "Archived ${rawBytes.size} raw byte(s) untouched (tagged Unvalidated)."
                    } else {
                        "Zero passive bytes received; full GATT & metadata report archived."
                    }
                )
            )

            val runId = "probe_${endedMs}_${UUID.randomUUID().toString().take(6)}"
            val reportJson = BleProbeSerializer.toJson(
                runId = runId,
                deviceName = activeDeviceName,
                deviceFingerprint = currentFingerprint,
                startedAtEpochMs = startedMs,
                completedAtEpochMs = endedMs,
                bondStateLabel = bondLbl,
                deviceTypeLabel = devTypeLbl,
                rssiDbm = rssiDbm,
                txPhyLabel = txPhyLbl,
                rxPhyLabel = rxPhyLbl,
                mtuNegotiated = negotiatedMtu,
                advertisedServiceUuids = activeAdvServiceUuids,
                advertisedManufacturerHex = activeAdvMfgHex,
                passiveListenSeconds = listenWindowSec,
                totalRawBytesCaptured = rawBytes.size,
                archivedCaptureId = archivedId,
                steps = steps,
                capabilities = capabilities,
                notificationProbes = notifResults,
                services = services
            )

            val draft = FullProbeReport(
                runId = runId,
                deviceName = activeDeviceName,
                deviceFingerprint = currentFingerprint,
                startedAtEpochMs = startedMs,
                completedAtEpochMs = endedMs,
                bondStateLabel = bondLbl,
                deviceTypeLabel = devTypeLbl,
                rssiDbm = rssiDbm,
                txPhyLabel = txPhyLbl,
                rxPhyLabel = rxPhyLbl,
                mtuNegotiated = negotiatedMtu,
                advertisedServiceUuids = activeAdvServiceUuids,
                advertisedManufacturerHex = activeAdvMfgHex,
                serviceCount = services.size,
                characteristicCount = allChars.size,
                descriptorCount = allDescs.size,
                readableCharCount = readable,
                readSuccessCount = readOk,
                notifiableCharCount = allChars.count { it.canNotify || it.canIndicate },
                writableCharCount = allChars.count { it.canWrite },
                vendorUuidCount = services.count { !it.isStandardSig } + allChars.count { !it.isStandardSig },
                passiveListenSeconds = listenWindowSec,
                totalRawBytesCaptured = rawBytes.size,
                archivedCaptureId = archivedId,
                steps = steps,
                capabilities = capabilities,
                notificationProbes = notifResults,
                services = services,
                rawJson = reportJson,
                summaryMarkdown = ""
            )
            val fullReport = draft.copy(summaryMarkdown = BleProbeSerializer.toMarkdown(draft))
            _lastProbeReport.value = fullReport
            saveSnapshotAndLog(services, startedMs, "FULL_PROBE_DONE")
            Result.success(fullReport)
        } catch (e: Exception) {
            localBuffer.logEvent(
                severity = DiagnosticSeverity.ERROR,
                subsystem = DiagnosticSubsystem.BLE,
                eventCode = "FULL_PROBE_ERR",
                message = "Full diagnostic probe failed: ${e.message ?: e::class.simpleName}",
                deviceFingerprint = currentFingerprint
            )
            Result.failure(e)
        } finally {
            synchronized(probeListenLock) { probeListeningCharUuid = null }
            _probeProgress.value = null
        }
    }

    @SuppressLint("MissingPermission")
    private suspend fun readAllServicesAndDescriptors(
        gatt: BluetoothGatt,
        readDescriptors: Boolean
    ): List<DiscoveredService>? {
        val servicesOut = mutableListOf<DiscoveredService>()
        for (svc in gatt.services) {
            if (activeGatt !== gatt) return null
            val svcUuid = svc.uuid.toString()
            val svcInfo = GattCatalog.classifyService(svcUuid)
            val charsOut = mutableListOf<DiscoveredCharacteristic>()
            for (ch in svc.characteristics) {
                if (activeGatt !== gatt) return null
                val chUuid = ch.uuid.toString()
                val chInfo = GattCatalog.classifyCharacteristic(chUuid)
                val props = ch.properties
                val canRead = (props and BluetoothGattCharacteristic.PROPERTY_READ) != 0
                val canNotify = (props and BluetoothGattCharacteristic.PROPERTY_NOTIFY) != 0
                val canIndicate = (props and BluetoothGattCharacteristic.PROPERTY_INDICATE) != 0
                val canWrite = (props and (BluetoothGattCharacteristic.PROPERTY_WRITE or BluetoothGattCharacteristic.PROPERTY_WRITE_NO_RESPONSE)) != 0
                val propFlags = buildList {
                    if (canRead) add("READ")
                    if (canNotify) add("NOTIFY")
                    if (canIndicate) add("INDICATE")
                    if (canWrite) add("WRITE")
                }.joinToString(" | ").ifEmpty { "NONE" }
                val hasCccd = ch.getDescriptor(UUID.fromString(GattCatalog.CCCD_UUID)) != null

                var readStatusText = if (canRead) "Skipped" else "Not readable"
                var byteLen = 0
                var hexSample = ""
                var hint = ""
                if (canRead) {
                    readDeferred = CompletableDeferred()
                    val reqOk = runCatching { gatt.readCharacteristic(ch) }.getOrDefault(false)
                    val res = if (reqOk) withTimeoutOrNull(2_500L) { readDeferred?.await() } else null
                    if (activeGatt !== gatt) return null
                    if (res == null) {
                        readStatusText = if (reqOk) "TIMEOUT" else "READ_REQUEST_REJECTED"
                    } else {
                        readStatusText = GattCatalog.gattStatusLabel(res.first)
                        if (res.first == BluetoothGatt.GATT_SUCCESS) {
                            byteLen = res.second.size
                            hexSample = RawChunker.toHex(res.second, maxBytes = 48)
                            hint = BleCapabilityAnalyzer.decodeStandardHint(chUuid, res.second)
                        }
                    }
                }

                val descOut = mutableListOf<DiscoveredDescriptor>()
                if (readDescriptors) {
                    for (d in ch.descriptors) {
                        if (activeGatt !== gatt) return null
                        val dUuid = d.uuid.toString()
                        descReadDeferred = CompletableDeferred()
                        val dOk = runCatching { gatt.readDescriptor(d) }.getOrDefault(false)
                        val dRes = if (dOk) withTimeoutOrNull(1_500L) { descReadDeferred?.await() } else null
                        val statusLbl = if (dRes == null) {
                            if (dOk) "TIMEOUT" else "READ_REJECTED"
                        } else {
                            GattCatalog.gattStatusLabel(dRes.first)
                        }
                        val dBytes = if (dRes != null && dRes.first == BluetoothGatt.GATT_SUCCESS) dRes.second else ByteArray(0)
                        descOut.add(
                            DiscoveredDescriptor(
                                uuid = dUuid,
                                shortUuid = GattCatalog.shortUuid(dUuid),
                                label = GattCatalog.classifyDescriptor(dUuid),
                                readStatus = statusLbl,
                                valueHex = RawChunker.toHex(dBytes, maxBytes = 24),
                                valueText = BleCapabilityAnalyzer.decodeDescriptorValue(dUuid, dBytes)
                            )
                        )
                    }
                }

                charsOut.add(
                    DiscoveredCharacteristic(
                        serviceUuid = svcUuid,
                        uuid = chUuid,
                        shortUuid = GattCatalog.shortUuid(chUuid),
                        label = chInfo.name,
                        isStandardSig = chInfo.isStandardSig,
                        propertiesText = propFlags,
                        canRead = canRead,
                        canNotify = canNotify,
                        canIndicate = canIndicate,
                        canWrite = canWrite,
                        hasCccd = hasCccd,
                        readStatus = readStatusText,
                        byteLength = byteLen,
                        sampleHex = hexSample,
                        decodedHint = hint,
                        descriptors = descOut
                    )
                )
            }
            servicesOut.add(
                DiscoveredService(
                    uuid = svcUuid,
                    shortUuid = GattCatalog.shortUuid(svcUuid),
                    label = svcInfo.name,
                    isStandardSig = svcInfo.isStandardSig,
                    characteristics = charsOut
                )
            )
        }
        return servicesOut
    }

    private suspend fun saveSnapshotAndLog(
        servicesOut: List<DiscoveredService>,
        startMs: Long,
        eventCode: String
    ) {
        val totalChars = servicesOut.sumOf { it.characteristics.size }
        val summaryJson = serializeServicesJson(servicesOut)
        localBuffer.saveGattSnapshot(
            deviceFingerprint = currentFingerprint,
            mtuNegotiated = negotiatedMtu,
            serviceCount = servicesOut.size,
            characteristicCount = totalChars,
            summaryJson = summaryJson
        )
        localBuffer.logEvent(
            severity = DiagnosticSeverity.INFO,
            subsystem = DiagnosticSubsystem.BLE,
            eventCode = eventCode,
            message = "GATT discovery found ${servicesOut.size} service(s), $totalChars char(s), MTU=$negotiatedMtu.",
            durationMs = System.currentTimeMillis() - startMs,
            deviceFingerprint = currentFingerprint
        )
    }

    @SuppressLint("MissingPermission")
    private fun writeDescriptorCompat(
        gatt: BluetoothGatt,
        descriptor: BluetoothGattDescriptor,
        value: ByteArray
    ): Boolean = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        gatt.writeDescriptor(descriptor, value) == 0
    } else {
        @Suppress("DEPRECATION")
        descriptor.value = value
        @Suppress("DEPRECATION")
        gatt.writeDescriptor(descriptor)
    }

    private fun createGattCallback(connectDeferred: CompletableDeferred<Int>) =
        object : BluetoothGattCallback() {
            override fun onConnectionStateChange(gatt: BluetoothGatt, status: Int, newState: Int) {
                if (newState == BluetoothProfile.STATE_CONNECTED && status == BluetoothGatt.GATT_SUCCESS) {
                    connectDeferred.complete(status)
                } else if (newState == BluetoothProfile.STATE_DISCONNECTED) {
                    if (!connectDeferred.isCompleted) connectDeferred.complete(status)
                    scope.launch {
                        localBuffer.logEvent(
                            severity = if (status == 0) DiagnosticSeverity.INFO else DiagnosticSeverity.WARN,
                            subsystem = DiagnosticSubsystem.BLE,
                            eventCode = "DISCONNECTED",
                            message = "GATT disconnected: ${GattCatalog.gattStatusLabel(status)}",
                            errorCode = GattCatalog.gattStatusLabel(status),
                            deviceFingerprint = currentFingerprint
                        )
                    }
                    _connectionState.value = BleConnectionState.Idle
                }
            }

            override fun onMtuChanged(gatt: BluetoothGatt, mtu: Int, status: Int) {
                mtuDeferred?.complete(mtu to status)
            }

            override fun onReadRemoteRssi(gatt: BluetoothGatt, rssi: Int, status: Int) {
                rssiDeferred?.complete(rssi to status)
            }

            override fun onPhyRead(gatt: BluetoothGatt, txPhy: Int, rxPhy: Int, status: Int) {
                phyDeferred?.complete(txPhy to rxPhy)
            }

            override fun onServicesDiscovered(gatt: BluetoothGatt, status: Int) {
                servicesDeferred?.complete(status)
            }

            @Deprecated("Deprecated in API 33")
            override fun onCharacteristicRead(
                gatt: BluetoothGatt,
                characteristic: BluetoothGattCharacteristic,
                status: Int
            ) {
                if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
                    @Suppress("DEPRECATION")
                    readDeferred?.complete(status to (characteristic.value ?: ByteArray(0)))
                }
            }

            override fun onCharacteristicRead(
                gatt: BluetoothGatt,
                characteristic: BluetoothGattCharacteristic,
                value: ByteArray,
                status: Int
            ) {
                readDeferred?.complete(status to value)
            }

            @Deprecated("Deprecated in API 33")
            override fun onDescriptorRead(
                gatt: BluetoothGatt,
                descriptor: BluetoothGattDescriptor,
                status: Int
            ) {
                if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
                    @Suppress("DEPRECATION")
                    descReadDeferred?.complete(status to (descriptor.value ?: ByteArray(0)))
                }
            }

            override fun onDescriptorRead(
                gatt: BluetoothGatt,
                descriptor: BluetoothGattDescriptor,
                status: Int,
                value: ByteArray
            ) {
                descReadDeferred?.complete(status to value)
            }

            @Deprecated("Deprecated in API 33")
            override fun onCharacteristicChanged(
                gatt: BluetoothGatt,
                characteristic: BluetoothGattCharacteristic
            ) {
                if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
                    @Suppress("DEPRECATION")
                    handleIncomingNotification(characteristic.uuid.toString(), characteristic.value ?: ByteArray(0))
                }
            }

            override fun onCharacteristicChanged(
                gatt: BluetoothGatt,
                characteristic: BluetoothGattCharacteristic,
                value: ByteArray
            ) {
                handleIncomingNotification(characteristic.uuid.toString(), value)
            }

            override fun onCharacteristicWrite(
                gatt: BluetoothGatt,
                characteristic: BluetoothGattCharacteristic,
                status: Int
            ) {
                writeDeferred?.complete(status)
            }

            override fun onDescriptorWrite(
                gatt: BluetoothGatt,
                descriptor: BluetoothGattDescriptor,
                status: Int
            ) {
                writeDeferred?.complete(status)
            }
        }

    @SuppressLint("MissingPermission")
    fun enableNotificationsForCapture(serviceUuid: String, charUuid: String) {
        val gatt = activeGatt ?: return
        val svcId = runCatching { UUID.fromString(serviceUuid) }.getOrNull() ?: return
        val chId = runCatching { UUID.fromString(charUuid) }.getOrNull() ?: return
        val ch = gatt.getService(svcId)?.getCharacteristic(chId) ?: return
        val cccd = ch.getDescriptor(UUID.fromString(GattCatalog.CCCD_UUID)) ?: return
        val canNotify = (ch.properties and BluetoothGattCharacteristic.PROPERTY_NOTIFY) != 0
        val canIndicate = (ch.properties and BluetoothGattCharacteristic.PROPERTY_INDICATE) != 0
        val payload = if (!canNotify && canIndicate) {
            BluetoothGattDescriptor.ENABLE_INDICATION_VALUE
        } else {
            BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE
        }
        scope.launch {
            if (activeGatt !== gatt) return@launch
            gatt.setCharacteristicNotification(ch, true)
            writeDeferred = CompletableDeferred()
            val ok = writeDescriptorCompat(gatt, cccd, payload)
            val status = if (ok) withTimeoutOrNull(3_000L) { writeDeferred?.await() } ?: -1 else -2
            localBuffer.logEvent(
                severity = if (status == 0) DiagnosticSeverity.INFO else DiagnosticSeverity.WARN,
                subsystem = DiagnosticSubsystem.BLE,
                eventCode = "CCCD_SUBSCRIBE",
                message = "Subscribe ${GattCatalog.shortUuid(charUuid)} -> ${GattCatalog.gattStatusLabel(status)}",
                errorCode = if (status == 0) "" else GattCatalog.gattStatusLabel(status),
                deviceFingerprint = currentFingerprint
            )
        }
    }

    @SuppressLint("MissingPermission")
    suspend fun sendExperimentalHexWrite(serviceUuid: String, charUuid: String, hexPayload: String): Result<String> {
        val gatt = activeGatt ?: return Result.failure(IllegalStateException("Not connected to a BLE device."))
        val bytes = RawChunker.parseHex(hexPayload)
            ?: return Result.failure(IllegalArgumentException("Enter valid even-length hex bytes (e.g. A0 01)."))
        val svcId = runCatching { UUID.fromString(serviceUuid) }.getOrNull()
            ?: return Result.failure(IllegalArgumentException("Invalid service UUID."))
        val chId = runCatching { UUID.fromString(charUuid) }.getOrNull()
            ?: return Result.failure(IllegalArgumentException("Invalid characteristic UUID."))
        val ch = gatt.getService(svcId)?.getCharacteristic(chId)
            ?: return Result.failure(IllegalStateException("Characteristic not found."))
        writeDeferred = CompletableDeferred()
        val ok = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            gatt.writeCharacteristic(ch, bytes, BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT) == 0
        } else {
            @Suppress("DEPRECATION")
            ch.value = bytes
            @Suppress("DEPRECATION")
            ch.writeType = BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT
            @Suppress("DEPRECATION")
            gatt.writeCharacteristic(ch)
        }
        val status = if (ok) withTimeoutOrNull(4_000L) { writeDeferred?.await() } ?: -1 else -2
        val label = GattCatalog.gattStatusLabel(status)
        localBuffer.logEvent(
            severity = if (status == 0) DiagnosticSeverity.WARN else DiagnosticSeverity.ERROR,
            subsystem = DiagnosticSubsystem.BLE,
            eventCode = "SANDBOX_WRITE",
            message = "Manual write to ${GattCatalog.shortUuid(charUuid)} (${bytes.size}B) -> $label",
            errorCode = if (status == 0) "" else label,
            deviceFingerprint = currentFingerprint,
            sampleHex = RawChunker.toHex(bytes, maxBytes = 24)
        )
        return if (status == 0) Result.success(label) else Result.failure(IllegalStateException(label))
    }

    fun startExploratoryCapture(kind: String) {
        val started = System.currentTimeMillis()
        synchronized(captureLock) {
            captureBuffer = ByteArrayOutputStream()
            _activeCapture.value = ActiveCaptureState(kind = kind, startedAtEpochMs = started, packetCount = 0, byteCount = 0)
        }
    }

    suspend fun stopAndSaveExploratoryCapture(): String {
        val active: ActiveCaptureState
        val bytes: ByteArray
        synchronized(captureLock) {
            active = _activeCapture.value ?: return "No active capture."
            _activeCapture.value = null
            bytes = captureBuffer.toByteArray()
            captureBuffer = ByteArrayOutputStream()
        }
        val ended = System.currentTimeMillis()
        if (bytes.isEmpty()) {
            return "Saved no payload — 0 bytes received during the window."
        }
        localBuffer.archiveRawBytes(
            sourcePipeline = "BLE_OPEN_GATT",
            captureKind = active.kind,
            deviceFingerprint = currentFingerprint,
            bytes = bytes,
            parserVersion = "raw_v1",
            startedAtEpochMs = active.startedAtEpochMs,
            endedAtEpochMs = ended,
            timezoneOffset = HealthRepository.currentTimezoneOffset(),
            unvalidated = true
        )
        return "Archived ${bytes.size} raw bytes (${active.packetCount} packets) tagged Unvalidated."
    }

    private fun handleIncomingNotification(charUuid: String, data: ByteArray) {
        val now = System.currentTimeMillis()
        synchronized(probeListenLock) {
            if (probeListeningCharUuid.equals(charUuid, ignoreCase = true)) {
                probePackets.add(now to data)
                probeAllRawBytes.write(data)
            }
        }
        synchronized(captureLock) {
            val active = _activeCapture.value
            if (active != null) {
                captureBuffer.write(data)
                _activeCapture.value = active.copy(
                    packetCount = active.packetCount + 1,
                    byteCount = active.byteCount + data.size
                )
            }
        }
        scope.launch {
            localBuffer.logEvent(
                severity = DiagnosticSeverity.INFO,
                subsystem = DiagnosticSubsystem.BLE,
                eventCode = "NOTIFY_RX",
                message = "Received ${data.size}B notification from ${GattCatalog.shortUuid(charUuid)}",
                deviceFingerprint = currentFingerprint,
                sampleHex = RawChunker.toHex(data, maxBytes = 24)
            )
        }
    }

    @SuppressLint("MissingPermission")
    fun disconnect() {
        stopScan()
        activeGatt?.let { gatt ->
            runCatching { gatt.disconnect() }
            runCatching { gatt.close() }
        }
        activeGatt = null
        activeDevice = null
        negotiatedMtu = 23
        if (_connectionState.value !is BleConnectionState.Idle) {
            _connectionState.value = BleConnectionState.Idle
        }
    }

    fun release() {
        disconnect()
        if (bondReceiverRegistered) {
            runCatching { appContext.unregisterReceiver(bondReceiver) }
            bondReceiverRegistered = false
        }
    }

    private fun deviceAlias(name: String, address: String): String =
        if (name.contains("E910", ignoreCase = true) || BleFilterHelper.isTargetMacMatch(address, _targetMacFilter.value)) {
            "E910"
        } else {
            name.take(6)
        }

    private fun serializeServicesJson(services: List<DiscoveredService>): String {
        val arr = JSONArray()
        services.forEach { s ->
            val cArr = JSONArray()
            s.characteristics.forEach { c ->
                cArr.put(
                    JSONObject().apply {
                        put("uuid", c.uuid)
                        put("label", c.label)
                        put("isStandardSig", c.isStandardSig)
                        put("properties", c.propertiesText)
                        put("hasCccd", c.hasCccd)
                        put("readStatus", c.readStatus)
                        put("byteLength", c.byteLength)
                        put("sampleHex", c.sampleHex)
                    }
                )
            }
            arr.put(
                JSONObject().apply {
                    put("uuid", s.uuid)
                    put("label", s.label)
                    put("isStandardSig", s.isStandardSig)
                    put("characteristics", cArr)
                }
            )
        }
        return arr.toString()
    }

    companion object {
        fun requiredPermissions(): Array<String> =
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                arrayOf(
                    android.Manifest.permission.BLUETOOTH_SCAN,
                    android.Manifest.permission.BLUETOOTH_CONNECT
                )
            } else {
                arrayOf(
                    android.Manifest.permission.BLUETOOTH,
                    android.Manifest.permission.BLUETOOTH_ADMIN,
                    android.Manifest.permission.ACCESS_FINE_LOCATION
                )
            }
    }
}
