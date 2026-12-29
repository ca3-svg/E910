package com.example.ui

import android.app.Application
import android.content.Intent
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.R
import com.example.core.ActiveCaptureState
import com.example.core.BleConnectionState
import com.example.core.BleGattManager
import com.example.core.BleScanFilterMode
import com.example.core.DiagnosticBundleOutput
import com.example.core.DiagnosticRedactor
import com.example.core.DiscoveredService
import com.example.core.FullProbeProgress
import com.example.core.FullProbeReport
import com.example.core.HealthConnectStatus
import com.example.core.HealthConnectSyncer
import com.example.core.HealthSyncWorker
import com.example.core.RemoteBridgeController
import com.example.core.RemoteBridgePolicy
import com.example.core.RemoteBridgeUiState
import com.example.core.RemoteProbeExecutionOutcome
import com.example.core.ScannedBleDevice
import com.example.core.SyncCoordinator
import com.example.data.DiagnosticSeverity
import com.example.data.DiagnosticSubsystem
import com.example.data.DiagnosticsAiService
import com.example.data.HealthRepository
import com.example.data.RedactionLevel
import com.example.data.local.AppDatabase
import com.example.data.local.LocalBufferRepository
import com.example.data.local.LocalDiagnosticEventEntity
import com.example.data.local.LocalDiagnosticReportEntity
import com.example.data.local.LocalGattSnapshotEntity
import com.example.data.local.LocalRawCaptureEntity
import com.example.data.providers.DiagnosticAiReviewProvider
import com.example.data.providers.FirebaseAuthProvider
import com.example.data.providers.FirestoreCloudVaultAdapter
import com.google.firebase.firestore.FirebaseFirestore
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

sealed interface DiagAiState {
    data object Idle : DiagAiState
    data object Reviewing : DiagAiState
    data class Success(val text: String) : DiagAiState
    data class Error(val message: String) : DiagAiState
}

class DevicesViewModel(application: Application) : AndroidViewModel(application) {

    private val localBuffer = LocalBufferRepository(
        AppDatabase.getInstance(application).localBufferDao()
    )
    private val db = FirebaseFirestore.getInstance(
        application.getString(R.string.firestore_database_id)
    )
    private val healthRepository = HealthRepository(db)
    private val authProvider = FirebaseAuthProvider()
    private val cloudVault = FirestoreCloudVaultAdapter(healthRepository)
    private val syncCoordinator = SyncCoordinator(application, localBuffer, authProvider, cloudVault)
    private val diagnosticAi: DiagnosticAiReviewProvider = DiagnosticsAiService()

    val hcSyncer = HealthConnectSyncer(application, localBuffer)
    val bleManager = BleGattManager(application, localBuffer)

    private val remoteBridge = RemoteBridgeController(
        localBuffer = localBuffer,
        authProvider = authProvider,
        repository = healthRepository,
        bleManager = bleManager,
        onExecuteReadOnlyProbe = { listenWindowSec, redactionLevel ->
            executeAndUploadProbe(listenWindowSec = listenWindowSec, redactionLevel = redactionLevel)
        }
    )

    val remoteBridgeState: StateFlow<RemoteBridgeUiState> = remoteBridge.uiState

    val backendLabel: String = cloudVault.backendLabel

    val bleConnectionState: StateFlow<BleConnectionState> = bleManager.connectionState
    val scannedDevices: StateFlow<List<ScannedBleDevice>> = bleManager.scannedDevices
    val allScannedDevices: StateFlow<List<ScannedBleDevice>> = bleManager.allScannedDevices
    val bondedDevices: StateFlow<List<ScannedBleDevice>> = bleManager.bondedDevices
    val scanFilterMode: StateFlow<BleScanFilterMode> = bleManager.scanFilterMode
    val targetMacFilter: StateFlow<String> = bleManager.targetMacFilter
    val bondStatusMessage: StateFlow<String?> = bleManager.bondStatusMessage
    val discoveredServices: StateFlow<List<DiscoveredService>> = bleManager.discoveredServices
    val activeCapture: StateFlow<ActiveCaptureState?> = bleManager.activeCapture
    val probeProgress: StateFlow<FullProbeProgress?> = bleManager.probeProgress
    val lastProbeReport: StateFlow<FullProbeReport?> = bleManager.lastProbeReport

    val rawCaptures: StateFlow<List<LocalRawCaptureEntity>> =
        localBuffer.rawCaptures.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val gattSnapshots: StateFlow<List<LocalGattSnapshotEntity>> =
        localBuffer.gattSnapshots.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val diagnosticEvents: StateFlow<List<LocalDiagnosticEventEntity>> =
        localBuffer.diagnosticEvents.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val diagnosticReports: StateFlow<List<LocalDiagnosticReportEntity>> =
        localBuffer.diagnosticReports.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val pendingQueueCount: StateFlow<Int> =
        localBuffer.pendingQueueTotal.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 0)

    private val cursorsMap: StateFlow<Map<String, String>> = localBuffer.allCursors
        .map { list -> list.associate { it.cursorKey to it.cursorValue } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyMap())

    val savedBleName: StateFlow<String?> = cursorsMap
        .map { it[LocalBufferRepository.CURSOR_BLE_NAME] }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    val savedBleAddress: StateFlow<String?> = cursorsMap
        .map { it[LocalBufferRepository.CURSOR_BLE_ADDRESS] }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    val savedSafFolderUri: StateFlow<String?> = cursorsMap
        .map { it[LocalBufferRepository.CURSOR_SAF_TREE_URI] }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    val syncIntervalHours: StateFlow<Long> = cursorsMap
        .map { it[LocalBufferRepository.CURSOR_SYNC_INTERVAL_HOURS]?.toLongOrNull() ?: 6L }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 6L)

    val lastSyncSummary: StateFlow<String?> = cursorsMap
        .map { it[LocalBufferRepository.CURSOR_LAST_SYNC_SUMMARY] }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    private val _hcStatus = MutableStateFlow(HealthConnectStatus(false, "Checking Health Connect…", false))
    val hcStatus: StateFlow<HealthConnectStatus> = _hcStatus.asStateFlow()

    private val _isSyncing = MutableStateFlow(false)
    val isSyncing: StateFlow<Boolean> = _isSyncing.asStateFlow()

    private val _statusBanner = MutableStateFlow<String?>(null)
    val statusBanner: StateFlow<String?> = _statusBanner.asStateFlow()

    private val _selectedRedaction = MutableStateFlow(RedactionLevel.METADATA_ONLY)
    val selectedRedaction: StateFlow<RedactionLevel> = _selectedRedaction.asStateFlow()

    private val _bundlePreview = MutableStateFlow<DiagnosticBundleOutput?>(null)
    val bundlePreview: StateFlow<DiagnosticBundleOutput?> = _bundlePreview.asStateFlow()

    private val _diagAiState = MutableStateFlow<DiagAiState>(DiagAiState.Idle)
    val diagAiState: StateFlow<DiagAiState> = _diagAiState.asStateFlow()

    private val _writeSandboxUnlocked = MutableStateFlow(false)
    val writeSandboxUnlocked: StateFlow<Boolean> = _writeSandboxUnlocked.asStateFlow()

    init {
        refreshHealthConnectStatus()
    }

    fun clearStatusBanner() {
        _statusBanner.value = null
    }

    fun refreshHealthConnectStatus() {
        viewModelScope.launch {
            _hcStatus.value = hcSyncer.getStatus()
        }
    }

    fun onSafFolderPicked(uri: Uri) {
        viewModelScope.launch {
            val resolver = getApplication<Application>().contentResolver
            runCatching {
                resolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
            }
            localBuffer.setCursor(LocalBufferRepository.CURSOR_SAF_TREE_URI, uri.toString())
            localBuffer.logEvent(
                severity = DiagnosticSeverity.INFO,
                subsystem = DiagnosticSubsystem.CSV,
                eventCode = "SAF_FOLDER_SET",
                message = "Saved persistent Dexcom G7 CSV folder URI."
            )
            _statusBanner.value = "Dexcom CSV folder linked. Scanning for new CSV files…"
            syncAllNow()
        }
    }

    fun setSyncInterval(hours: Long) {
        viewModelScope.launch {
            localBuffer.setCursor(LocalBufferRepository.CURSOR_SYNC_INTERVAL_HOURS, hours.toString())
            HealthSyncWorker.schedulePeriodic(getApplication(), hours)
            _statusBanner.value = "Background sync scheduled every ${hours}h."
        }
    }

    fun syncAllNow() {
        if (_isSyncing.value) return
        viewModelScope.launch {
            _isSyncing.value = true
            try {
                val report = syncCoordinator.runFullSync(trigger = "manual")
                _statusBanner.value = report.summary
                refreshHealthConnectStatus()
            } catch (e: Exception) {
                _statusBanner.value = "Sync failed: ${e.message ?: "check connection"}"
            } finally {
                _isSyncing.value = false
            }
        }
    }

    fun startBleScan() = bleManager.startScan()
    fun stopBleScan() = bleManager.stopScan()
    fun setScanFilterMode(mode: BleScanFilterMode) = bleManager.setScanFilterMode(mode)
    fun setTargetMacFilter(mac: String) = bleManager.setTargetMacFilter(mac)
    fun refreshBondedDevices() = bleManager.refreshBondedDevices()
    fun clearBondStatusMessage() = bleManager.clearBondStatusMessage()
    fun pairDevice(address: String) {
        val res = bleManager.pairDevice(address)
        res.onFailure { _statusBanner.value = it.message ?: "Could not start pairing." }
    }
    fun connectByMac(address: String, displayName: String = "E910 Band") =
        bleManager.connectByMac(address, displayName)
    fun connectAndProbe(device: ScannedBleDevice) = bleManager.connectAndProbeReadOnly(device.address, device.name)
    fun reconnectSavedBand() {
        val addr = savedBleAddress.value ?: return
        val name = savedBleName.value ?: "E910 Band"
        bleManager.connectAndProbeReadOnly(addr, name)
    }
    fun disconnectBle() = bleManager.disconnect()
    fun subscribeNotifications(serviceUuid: String, charUuid: String) =
        bleManager.enableNotificationsForCapture(serviceUuid, charUuid)

    fun setRemoteBridgeEnabled(enabled: Boolean) = remoteBridge.setLocalToggleEnabled(enabled)
    fun setDiagnosticsScreenVisible(visible: Boolean) = remoteBridge.setDiagnosticsScreenVisible(visible)

    fun runFullDiagnosticProbe(listenWindowSec: Int = 10) {
        if (probeProgress.value != null) return
        viewModelScope.launch {
            val res = executeAndUploadProbe(
                listenWindowSec = listenWindowSec,
                redactionLevel = RedactionLevel.MASKED_SAMPLES
            )
            res.fold(
                onSuccess = { outcome ->
                    refreshDiagnosticPreview()
                    val chunkSuffix = if (outcome.captureId != null) " (chunked full JSON uploaded)" else " (uploaded)"
                    val cloudNote = if (authProvider.currentUserId() != null) chunkSuffix else " (saved locally)"
                    _statusBanner.value = "Full diagnostic probe complete: ${outcome.serviceCount} services, ${outcome.characteristicCount} chars$cloudNote."
                },
                onFailure = { err ->
                    _statusBanner.value = "Probe failed: ${err.message ?: "check BLE connection"}"
                }
            )
        }
    }

    private suspend fun executeAndUploadProbe(
        listenWindowSec: Int,
        redactionLevel: RedactionLevel
    ): Result<RemoteProbeExecutionOutcome> {
        val safeWindow = listenWindowSec.coerceIn(
            RemoteBridgePolicy.MIN_LISTEN_WINDOW_SEC,
            RemoteBridgePolicy.MAX_LISTEN_WINDOW_SEC
        )
        val probeRes = bleManager.runFullDiagnosticProbe(listenWindowSec = safeWindow)
        val report = probeRes.getOrElse { return Result.failure(it) }

        val prepared = RemoteBridgePolicy.prepareReportUpload(
            title = "Full Probe: ${report.deviceFingerprint} (${report.serviceCount} svc)",
            redactionLevel = redactionLevel,
            rawBundleJson = report.rawJson,
            deviceFingerprint = report.deviceFingerprint,
            serviceCount = report.serviceCount,
            characteristicCount = report.characteristicCount,
            descriptorCount = report.descriptorCount,
            eventCount = report.steps.size
        )

        var overflowCaptureId: String? = null
        var overflowUploaded = true
        val uid = authProvider.currentUserId()
        if (prepared.shouldChunk) {
            val cap = localBuffer.archiveRawBytes(
                sourcePipeline = "BLE_DIAG_REPORT",
                captureKind = "PROBE_REPORT_JSON",
                deviceFingerprint = report.deviceFingerprint,
                bytes = prepared.fullUtf8Bytes,
                parserVersion = "probe_v1",
                startedAtEpochMs = report.startedAtEpochMs,
                endedAtEpochMs = report.completedAtEpochMs,
                timezoneOffset = HealthRepository.currentTimezoneOffset(),
                unvalidated = true
            )
            overflowCaptureId = cap.captureId
            overflowUploaded = false
            if (!uid.isNullOrBlank()) {
                val chunks = localBuffer.getChunksForCapture(cap.captureId)
                val capUpload = cloudVault.pushRawCapture(uid, cap, chunks)
                if (capUpload.isSuccess) {
                    localBuffer.markCaptureSynced(cap.captureId)
                    overflowUploaded = true
                }
            }
        }

        val savedReport = localBuffer.saveDiagnosticReport(
            title = prepared.title,
            redactionLevel = prepared.redactionLevel.name,
            bundleJson = prepared.inlineBundleJson,
            aiReviewText = "",
            eventCount = report.steps.size
        )

        if (!uid.isNullOrBlank() && overflowUploaded) {
            val repUpload = healthRepository.uploadDiagnosticReport(
                userId = uid,
                report = savedReport,
                fullPayloadCaptureId = overflowCaptureId,
                fullPayloadSha256 = if (prepared.shouldChunk) prepared.fullSha256 else null,
                fullPayloadByteLength = if (prepared.shouldChunk) prepared.fullByteLength else null,
                payloadChunked = prepared.shouldChunk
            )
            if (repUpload.isSuccess) {
                localBuffer.markDiagnosticReportSynced(savedReport.reportId)
                remoteBridge.notifyReportUploaded(savedReport.reportId)
            }
        }

        return Result.success(
            RemoteProbeExecutionOutcome(
                reportId = savedReport.reportId,
                captureId = overflowCaptureId,
                serviceCount = report.serviceCount,
                characteristicCount = report.characteristicCount
            )
        )
    }

    fun saveTextToUri(uri: Uri, content: String, label: String) {
        viewModelScope.launch {
            runCatching {
                getApplication<Application>().contentResolver.openOutputStream(uri)?.use { stream ->
                    stream.write(content.toByteArray(Charsets.UTF_8))
                } ?: error("Could not open file output stream.")
            }.onSuccess {
                _statusBanner.value = "Saved $label successfully."
            }.onFailure { err ->
                _statusBanner.value = "Save failed: ${err.message ?: "unable to write file"}"
            }
        }
    }

    fun startCapture(kind: String) = bleManager.startExploratoryCapture(kind)
    fun stopCaptureAndSave() {
        viewModelScope.launch {
            _statusBanner.value = bleManager.stopAndSaveExploratoryCapture()
        }
    }

    fun setWriteSandboxUnlocked(unlocked: Boolean) {
        _writeSandboxUnlocked.value = unlocked
        viewModelScope.launch {
            localBuffer.logEvent(
                severity = DiagnosticSeverity.WARN,
                subsystem = DiagnosticSubsystem.BLE,
                eventCode = if (unlocked) "SANDBOX_UNLOCKED" else "SANDBOX_LOCKED",
                message = if (unlocked) "Developer unlocked experimental BLE write sandbox." else "Locked experimental BLE write sandbox."
            )
        }
    }

    fun sendExperimentalWrite(serviceUuid: String, charUuid: String, hexPayload: String) {
        if (!_writeSandboxUnlocked.value) return
        viewModelScope.launch {
            val res = bleManager.sendExperimentalHexWrite(serviceUuid, charUuid, hexPayload)
            _statusBanner.value = res.fold(
                onSuccess = { "Experimental write response: $it" },
                onFailure = { "Write rejected: ${it.message}" }
            )
        }
    }

    fun clearDiagnosticLogs() {
        viewModelScope.launch {
            localBuffer.clearDiagnosticEvents()
            _bundlePreview.value = null
            _statusBanner.value = "Cleared local diagnostic timeline."
        }
    }

    fun setRedactionLevel(level: RedactionLevel) {
        _selectedRedaction.value = level
        refreshDiagnosticPreview()
    }

    fun refreshDiagnosticPreview() {
        viewModelScope.launch {
            val level = _selectedRedaction.value
            val latestGatt = gattSnapshots.value.firstOrNull()
            val events = localBuffer.getRecentDiagnosticEvents()
            val captures = rawCaptures.value
            val optIn = if (level == RedactionLevel.OPT_IN_READINGS) {
                localBuffer.getRecentRecordsSnapshot()
            } else {
                emptyList()
            }
            _bundlePreview.value = DiagnosticRedactor.buildBundle(
                redactionLevel = level,
                gattSnapshot = latestGatt,
                events = events,
                rawCaptures = captures,
                optInRecords = optIn,
                fullProbeJson = lastProbeReport.value?.rawJson
            )
        }
    }

    fun saveAndReviewWithDiagnosticAi(focusQuestion: String) {
        if (_diagAiState.value is DiagAiState.Reviewing) return
        viewModelScope.launch {
            val bundle = _bundlePreview.value ?: run {
                val level = _selectedRedaction.value
                val optIn = if (level == RedactionLevel.OPT_IN_READINGS) localBuffer.getRecentRecordsSnapshot() else emptyList()
                DiagnosticRedactor.buildBundle(
                    redactionLevel = level,
                    gattSnapshot = gattSnapshots.value.firstOrNull(),
                    events = localBuffer.getRecentDiagnosticEvents(),
                    rawCaptures = rawCaptures.value,
                    optInRecords = optIn,
                    fullProbeJson = lastProbeReport.value?.rawJson
                ).also { _bundlePreview.value = it }
            }
            _diagAiState.value = DiagAiState.Reviewing
            val res = diagnosticAi.reviewDiagnosticBundle(
                bundleJson = bundle.jsonText,
                redactionLevelLabel = bundle.redactionLevel.label,
                focusQuestion = focusQuestion
            )
            res.fold(
                onSuccess = { review ->
                    localBuffer.saveDiagnosticReport(
                        title = bundle.title,
                        redactionLevel = bundle.redactionLevel.name,
                        bundleJson = bundle.jsonText,
                        aiReviewText = review,
                        eventCount = bundle.eventCount
                    )
                    _diagAiState.value = DiagAiState.Success(review)
                    _statusBanner.value = "Diagnostic AI review saved locally."
                },
                onFailure = { err ->
                    _diagAiState.value = DiagAiState.Error(err.localizedMessage ?: "Diagnostic AI review failed.")
                }
            )
        }
    }

    fun saveBundleLocallyOnly() {
        val bundle = _bundlePreview.value ?: return
        viewModelScope.launch {
            localBuffer.saveDiagnosticReport(
                title = bundle.title,
                redactionLevel = bundle.redactionLevel.name,
                bundleJson = bundle.jsonText,
                aiReviewText = "",
                eventCount = bundle.eventCount
            )
            _statusBanner.value = "Saved diagnostic report bundle (${bundle.redactionLevel.name})."
        }
    }

    fun clearDiagAiState() {
        _diagAiState.value = DiagAiState.Idle
    }

    override fun onCleared() {
        remoteBridge.release()
        bleManager.release()
        super.onCleared()
    }
}
