package com.example.core

import android.os.Build
import com.example.BuildConfig
import com.example.data.DiagnosticSeverity
import com.example.data.DiagnosticSubsystem
import com.example.data.HealthRepository
import com.example.data.RedactionLevel
import com.example.data.local.LocalBufferRepository
import com.example.data.providers.AuthProvider
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.launch

data class RemoteBridgeUiState(
    val isEnabled: Boolean = false,
    val isDiagnosticsVisible: Boolean = false,
    val isListening: Boolean = false,
    val isSignedIn: Boolean = false,
    val activeCommandId: String? = null,
    val lastReportId: String = "",
    val lastHeartbeatEpochMs: Long = 0L,
    val statusNote: String = "Off by default. Toggle ON while viewing Diag to allow bounded read-only probes."
)

data class RemoteProbeExecutionOutcome(
    val reportId: String,
    val captureId: String?,
    val serviceCount: Int,
    val characteristicCount: Int
)

/**
 * Diagnostics-screen-scoped Firestore mailbox listener for the Phase 1 remote MCP bridge.
 * - Defaults OFF.
 * - Attaches command listener ONLY when signed in, Diag tab is visible, and local toggle is ON.
 * - Detaches immediately when leaving the Diag tab, backgrounding the app, or toggling OFF.
 * - Never exposes arbitrary BLE writes, UUID payloads, resets, unpairing, DFU, deletes, or remote settings.
 */
class RemoteBridgeController(
    private val localBuffer: LocalBufferRepository,
    private val authProvider: AuthProvider,
    private val repository: HealthRepository,
    private val bleManager: BleGattManager,
    private val onExecuteReadOnlyProbe: suspend (listenWindowSec: Int, redactionLevel: RedactionLevel) -> Result<RemoteProbeExecutionOutcome>
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var commandListenerJob: Job? = null
    private var heartbeatJob: Job? = null
    private val processedIds = HashSet<String>()

    private val _uiState = MutableStateFlow(RemoteBridgeUiState())
    val uiState: StateFlow<RemoteBridgeUiState> = _uiState.asStateFlow()

    @Volatile private var lastReportId: String = ""

    init {
        scope.launch {
            val saved = localBuffer.getCursor(LocalBufferRepository.CURSOR_REMOTE_BRIDGE_ENABLED) == "true"
            _uiState.value = _uiState.value.copy(
                isEnabled = saved,
                isSignedIn = !authProvider.currentUserId().isNullOrBlank()
            )
            reconcileListener()
        }
    }

    fun setLocalToggleEnabled(enabled: Boolean) {
        _uiState.value = _uiState.value.copy(isEnabled = enabled)
        scope.launch {
            localBuffer.setCursor(LocalBufferRepository.CURSOR_REMOTE_BRIDGE_ENABLED, enabled.toString())
            localBuffer.logEvent(
                severity = DiagnosticSeverity.INFO,
                subsystem = DiagnosticSubsystem.SYNC,
                eventCode = if (enabled) "MCP_BRIDGE_ON" else "MCP_BRIDGE_OFF",
                message = if (enabled) {
                    "Owner enabled local Remote MCP Bridge (Diag screen only, read-only probes)."
                } else {
                    "Owner disabled local Remote MCP Bridge."
                }
            )
            reconcileListener()
            publishHeartbeatNow()
        }
    }

    fun setDiagnosticsScreenVisible(visible: Boolean) {
        val current = _uiState.value
        if (current.isDiagnosticsVisible == visible) return
        _uiState.value = current.copy(isDiagnosticsVisible = visible)
        scope.launch {
            reconcileListener()
            publishHeartbeatNow()
        }
    }

    fun notifyReportUploaded(reportId: String) {
        lastReportId = reportId
        _uiState.value = _uiState.value.copy(lastReportId = reportId)
        scope.launch { publishHeartbeatNow() }
    }

    private fun reconcileListener() {
        val uid = authProvider.currentUserId()
        val state = _uiState.value
        val shouldListen = !uid.isNullOrBlank() && state.isDiagnosticsVisible && state.isEnabled

        _uiState.value = state.copy(
            isSignedIn = !uid.isNullOrBlank(),
            isListening = shouldListen,
            statusNote = when {
                uid.isNullOrBlank() -> "Sign in with Google to enable Remote MCP Bridge."
                !state.isEnabled -> "Off — remote probe requests are ignored."
                !state.isDiagnosticsVisible -> "Paused — keep the Diag tab visible to accept probes."
                state.activeCommandId != null -> "Running bounded probe (${state.activeCommandId})…"
                else -> "Listening (read-only MASKED_SAMPLES probes, 5–20s)."
            }
        )

        if (!shouldListen) {
            commandListenerJob?.cancel()
            commandListenerJob = null
            heartbeatJob?.cancel()
            heartbeatJob = null
            return
        }

        if (commandListenerJob?.isActive != true) {
            commandListenerJob = scope.launch {
                repository.observePendingBridgeCommands(uid)
                    .catch { err ->
                        _uiState.value = _uiState.value.copy(
                            statusNote = "Bridge listener error: ${err.message ?: "check rules/network"}"
                        )
                    }
                    .collect { commands ->
                        for (cmd in commands) {
                            handleIncomingCommand(uid, cmd)
                        }
                    }
            }
        }

        if (heartbeatJob?.isActive != true) {
            heartbeatJob = scope.launch {
                while (true) {
                    publishHeartbeatNow()
                    delay(RemoteBridgePolicy.HEARTBEAT_INTERVAL_MS)
                }
            }
        }
    }

    private suspend fun handleIncomingCommand(uid: String, cmd: RemoteBridgeCommand) {
        synchronized(processedIds) {
            if (processedIds.contains(cmd.commandId)) return
        }

        val state = _uiState.value
        val validation = RemoteBridgePolicy.validateCommand(
            cmd = cmd,
            ownerUid = uid,
            isDiagnosticsScreenVisible = state.isDiagnosticsVisible,
            isRemoteBridgeEnabled = state.isEnabled,
            activeCommandId = state.activeCommandId
        )

        if (validation is RemoteBridgeValidation.Rejected) {
            if (validation.code == "EXPIRED") {
                repository.updateBridgeCommandStatus(
                    userId = uid,
                    commandId = cmd.commandId,
                    status = "EXPIRED",
                    errorCode = validation.code,
                    errorMessage = validation.reason
                )
                synchronized(processedIds) { processedIds.add(cmd.commandId) }
            } else if (validation.code in setOf("DISALLOWED_FIELDS", "COMMAND_NOT_ALLOWED", "PROBE_NOT_ALLOWED", "WINDOW_OUT_OF_BOUNDS", "REDACTION_NOT_ALLOWED")) {
                repository.updateBridgeCommandStatus(
                    userId = uid,
                    commandId = cmd.commandId,
                    status = "DENIED",
                    errorCode = validation.code,
                    errorMessage = validation.reason
                )
                synchronized(processedIds) { processedIds.add(cmd.commandId) }
            }
            return
        }

        synchronized(processedIds) { processedIds.add(cmd.commandId) }
        val startedMs = System.currentTimeMillis()
        _uiState.value = _uiState.value.copy(
            activeCommandId = cmd.commandId,
            statusNote = "Running remote probe (${cmd.listenWindowSec}s, MASKED_SAMPLES)…"
        )
        publishHeartbeatNow()

        repository.updateBridgeCommandStatus(
            userId = uid,
            commandId = cmd.commandId,
            status = "RUNNING",
            startedAtEpochMs = startedMs
        )

        val outcome = try {
            onExecuteReadOnlyProbe(cmd.listenWindowSec, RedactionLevel.MASKED_SAMPLES)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }

        val completedMs = System.currentTimeMillis()
        outcome.fold(
            onSuccess = { res ->
                lastReportId = res.reportId
                repository.updateBridgeCommandStatus(
                    userId = uid,
                    commandId = cmd.commandId,
                    status = "COMPLETED",
                    startedAtEpochMs = startedMs,
                    completedAtEpochMs = completedMs,
                    resultReportId = res.reportId,
                    resultCaptureId = res.captureId.orEmpty()
                )
                _uiState.value = _uiState.value.copy(
                    activeCommandId = null,
                    lastReportId = res.reportId,
                    statusNote = "Completed ${cmd.commandId}: ${res.serviceCount} svc, ${res.characteristicCount} chars uploaded."
                )
            },
            onFailure = { err ->
                val rawMsg = DiagnosticRedactor.scrubSensitiveText(err.message ?: "Probe failed")
                val errCode = when {
                    rawMsg.contains("Connect", ignoreCase = true) -> "BAND_UNREACHABLE"
                    rawMsg.contains("133") -> "GATT_133"
                    rawMsg.contains("permission", ignoreCase = true) -> "PERMISSION_MISSING"
                    else -> "PROBE_FAILED"
                }
                repository.updateBridgeCommandStatus(
                    userId = uid,
                    commandId = cmd.commandId,
                    status = "FAILED",
                    startedAtEpochMs = startedMs,
                    completedAtEpochMs = completedMs,
                    errorCode = errCode,
                    errorMessage = rawMsg.take(280)
                )
                _uiState.value = _uiState.value.copy(
                    activeCommandId = null,
                    statusNote = "Last remote probe failed ($errCode): ${rawMsg.take(80)}"
                )
            }
        )
        publishHeartbeatNow()
    }

    suspend fun publishHeartbeatNow() {
        val uid = authProvider.currentUserId() ?: return
        val state = _uiState.value
        val conn = bleManager.connectionState.value
        val bandConnLabel = when (conn) {
            is BleConnectionState.Connected -> "CONNECTED"
            is BleConnectionState.Connecting -> "CONNECTING"
            is BleConnectionState.Probing -> "PROBING"
            is BleConnectionState.Scanning -> "SCANNING"
            is BleConnectionState.Error -> "ERROR"
            BleConnectionState.Idle -> "DISCONNECTED"
        }
        val bandBondLabel = when (conn) {
            is BleConnectionState.Connected -> conn.bondStateLabel
            else -> "UNKNOWN"
        }
        val nowMs = System.currentTimeMillis()
        repository.upsertBridgeStatus(
            userId = uid,
            deviceId = RemoteBridgePolicy.DEFAULT_DEVICE_ID,
            bridgeEnabled = state.isEnabled,
            diagnosticsScreenOpen = state.isDiagnosticsVisible,
            blePermissionGranted = bleManager.hasBlePermissions(),
            bluetoothEnabled = bleManager.isBluetoothEnabled(),
            bandBondState = bandBondLabel,
            bandConnectionState = bandConnLabel,
            activeCommandId = state.activeCommandId.orEmpty(),
            lastReportId = lastReportId,
            lastHeartbeatEpochMs = nowMs,
            appVersion = BuildConfig.VERSION_NAME,
            osApi = Build.VERSION.SDK_INT
        )
        _uiState.value = _uiState.value.copy(lastHeartbeatEpochMs = nowMs)
    }

    fun release() {
        commandListenerJob?.cancel()
        heartbeatJob?.cancel()
        scope.cancel()
    }
}
