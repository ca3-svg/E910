package com.example.ui.screens

import android.content.Intent
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.BugReport
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.Terminal
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.R
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.SaveAlt
import androidx.compose.material3.LinearProgressIndicator
import com.example.core.BleConnectionState
import com.example.core.DiagnosticBundleOutput
import com.example.core.DiscoveredService
import com.example.core.FullProbeProgress
import com.example.core.FullProbeReport
import com.example.core.ProbeStepStatus
import com.example.core.RemoteBridgeUiState
import com.example.data.DiagnosticSubsystem
import com.example.data.HealthRepository
import com.example.data.RedactionLevel
import com.example.data.local.LocalDiagnosticEventEntity
import com.example.data.local.LocalDiagnosticReportEntity
import com.example.ui.DevicesViewModel
import com.example.ui.DiagAiState
import com.example.ui.components.CautionBanner
import com.example.ui.theme.HealthCoachColors

fun LazyListScope.devicesDiagnosticsContent(
    devicesVm: DevicesViewModel,
    bleState: BleConnectionState,
    remoteBridgeState: RemoteBridgeUiState,
    probeProgress: FullProbeProgress?,
    lastProbeReport: FullProbeReport?,
    discoveredServices: List<DiscoveredService>,
    diagnosticEvents: List<LocalDiagnosticEventEntity>,
    diagnosticReports: List<LocalDiagnosticReportEntity>,
    selectedRedaction: RedactionLevel,
    bundlePreview: DiagnosticBundleOutput?,
    diagAiState: DiagAiState,
    writeSandboxUnlocked: Boolean,
    onShowMessage: (String) -> Unit
) {
    item(key = "diag_banner") {
        CautionBanner(
            title = stringResource(R.string.diagnostics_mode_banner),
            body = stringResource(R.string.diagnostics_mode_subtitle),
            icon = Icons.Outlined.Terminal
        )
    }

    // Remote MCP Bridge (Diag screen only, OFF by default)
    item(key = "diag_remote_mcp_bridge") {
        val statusLabel = when {
            !remoteBridgeState.isSignedIn -> "Sign in required"
            !remoteBridgeState.isEnabled -> "Off"
            remoteBridgeState.activeCommandId != null -> "Running"
            remoteBridgeState.isListening -> "Listening"
            else -> "Paused"
        }
        val statusBg = if (remoteBridgeState.isListening) {
            HealthCoachColors.semantic.userObservationBg
        } else {
            MaterialTheme.colorScheme.surfaceContainerHigh
        }
        val statusFg = if (remoteBridgeState.isListening) {
            HealthCoachColors.semantic.userObservationFg
        } else {
            MaterialTheme.colorScheme.onSurfaceVariant
        }

        Card(
            shape = MaterialTheme.shapes.large,
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLowest)
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text("Remote MCP Bridge", style = MaterialTheme.typography.titleMedium)
                            Surface(color = statusBg, shape = RoundedCornerShape(50.dp)) {
                                Text(
                                    text = statusLabel,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = statusFg,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                                )
                            }
                        }
                        Text(
                            text = "Off by default. Only accepts named read-only probes (5–20s, MASKED_SAMPLES, MAC/email scrubbed) while this Diag tab is open.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(
                        checked = remoteBridgeState.isEnabled,
                        onCheckedChange = { devicesVm.setRemoteBridgeEnabled(it) },
                        modifier = Modifier.testTag("remote_bridge_toggle")
                    )
                }
                Text(
                    text = remoteBridgeState.statusNote,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary
                )
                Text(
                    text = "Blocked remotely: arbitrary BLE writes, UUID/hex payloads, pairing resets, firmware/DFU, deletes, and settings.",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                if (remoteBridgeState.lastHeartbeatEpochMs > 0L || remoteBridgeState.lastReportId.isNotBlank()) {
                    Text(
                        text = buildString {
                            if (remoteBridgeState.lastHeartbeatEpochMs > 0L) {
                                append("Heartbeat: ${HealthRepository.formatEpoch(remoteBridgeState.lastHeartbeatEpochMs)}")
                            }
                            if (remoteBridgeState.lastReportId.isNotBlank()) {
                                if (isNotEmpty()) append(" • ")
                                append("Last report: ${remoteBridgeState.lastReportId}")
                            }
                        },
                        style = MaterialTheme.typography.labelSmall,
                        fontFamily = FontFamily.Monospace,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }

    // 0. Full Device Diagnostic Probe Suite + Direct Export for AI
    item(key = "diag_full_probe_suite") {
        val context = LocalContext.current
        val isConnected = bleState is BleConnectionState.Connected
        val saveJsonLauncher = rememberLauncherForActivityResult(
            contract = ActivityResultContracts.CreateDocument("application/json")
        ) { uri ->
            val report = lastProbeReport ?: return@rememberLauncherForActivityResult
            if (uri != null) {
                devicesVm.saveTextToUri(uri, report.rawJson, "diagnostic probe JSON")
            }
        }
        val saveMdLauncher = rememberLauncherForActivityResult(
            contract = ActivityResultContracts.CreateDocument("text/markdown")
        ) { uri ->
            val report = lastProbeReport ?: return@rememberLauncherForActivityResult
            if (uri != null) {
                devicesVm.saveTextToUri(uri, report.summaryMarkdown, "diagnostic probe Markdown")
            }
        }

        Card(
            shape = MaterialTheme.shapes.large,
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLowest)
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Full Device Diagnostic Probe", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                    Surface(
                        color = HealthCoachColors.semantic.cautionBg,
                        shape = RoundedCornerShape(50.dp)
                    ) {
                        Text(
                            text = "Read-Only",
                            style = MaterialTheme.typography.labelSmall,
                            color = HealthCoachColors.semantic.cautionFg,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                        )
                    }
                }
                Text(
                    text = "Tests radio/RSSI/PHY/MTU/bond, reads every GATT service, characteristic & descriptor, builds the sensor capability matrix, and listens passively to all CCCD notification streams (10s). Archives raw bytes untouched.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                if (probeProgress != null) {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            text = "Step ${probeProgress.stepIndex}/${probeProgress.totalSteps}: ${probeProgress.currentLabel}",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary
                        )
                        LinearProgressIndicator(
                            progress = { probeProgress.stepIndex.toFloat() / probeProgress.totalSteps.coerceAtLeast(1) },
                            modifier = Modifier.fillMaxWidth().height(8.dp)
                        )
                    }
                } else {
                    Button(
                        onClick = { devicesVm.runFullDiagnosticProbe(listenWindowSec = 10) },
                        enabled = isConnected,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("diag_run_full_probe_button")
                    ) {
                        Icon(Icons.Outlined.BugReport, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(if (isConnected) "Run Full Diagnostic Probe (10s)" else "Connect Device in Sources First")
                    }
                }

                if (lastProbeReport != null) {
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                        shape = MaterialTheme.shapes.medium,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text(
                                text = "Latest Probe: ${lastProbeReport.deviceFingerprint} (${lastProbeReport.bondStateLabel})",
                                style = MaterialTheme.typography.titleSmall
                            )
                            Text(
                                text = "RSSI ${lastProbeReport.rssiDbm ?: "N/A"} dBm • MTU ${lastProbeReport.mtuNegotiated} • ${lastProbeReport.txPhyLabel}/${lastProbeReport.rxPhyLabel}",
                                style = MaterialTheme.typography.labelSmall,
                                fontFamily = FontFamily.Monospace
                            )
                            Text(
                                text = "${lastProbeReport.serviceCount} svc • ${lastProbeReport.characteristicCount} chars (${lastProbeReport.readSuccessCount}/${lastProbeReport.readableCharCount} read ok) • ${lastProbeReport.descriptorCount} desc • ${lastProbeReport.vendorUuidCount} vendor UUIDs • ${lastProbeReport.totalRawBytesCaptured}B RX",
                                style = MaterialTheme.typography.labelSmall,
                                fontFamily = FontFamily.Monospace,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )

                            lastProbeReport.steps.forEach { step ->
                                val badgeColor = when (step.status) {
                                    ProbeStepStatus.PASS -> HealthCoachColors.semantic.userObservationFg
                                    ProbeStepStatus.WARN -> HealthCoachColors.semantic.cautionFg
                                    ProbeStepStatus.FAIL -> MaterialTheme.colorScheme.error
                                    ProbeStepStatus.INFO, ProbeStepStatus.SKIPPED -> MaterialTheme.colorScheme.onSurfaceVariant
                                }
                                Text(
                                    text = "[${step.status.label}] ${step.title} (${step.durationMs}ms): ${step.detail}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = badgeColor
                                )
                            }

                            Text(
                                text = "Capability Matrix:",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.padding(top = 4.dp)
                            )
                            lastProbeReport.capabilities.forEach { cap ->
                                Text(
                                    text = "• ${cap.capability} (${cap.sigUuidHint}): ${cap.statusLabel}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (cap.statusLabel == "EXPOSED (SIG)") MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }

                            if (lastProbeReport.notificationProbes.isNotEmpty()) {
                                Text(
                                    text = "Passive Notify Probe:",
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    modifier = Modifier.padding(top = 4.dp)
                                )
                                lastProbeReport.notificationProbes.forEach { n ->
                                    Text(
                                        text = "• ${n.shortUuid} (${n.mode}): ${n.cccdWriteStatus} • ${n.packetsReceived} pkt / ${n.bytesReceived}B",
                                        style = MaterialTheme.typography.labelSmall,
                                        fontFamily = FontFamily.Monospace
                                    )
                                }
                            }
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(
                            onClick = {
                                val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                                cm?.setPrimaryClip(ClipData.newPlainText("E910 Diagnostic Probe", lastProbeReport.summaryMarkdown))
                                onShowMessage("Copied probe summary to clipboard — paste into AI chat!")
                            },
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("probe_copy_clipboard_button")
                        ) {
                            Icon(Icons.Outlined.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Copy", maxLines = 1)
                        }
                        OutlinedButton(
                            onClick = {
                                val sendIntent = Intent(Intent.ACTION_SEND).apply {
                                    type = "text/plain"
                                    putExtra(Intent.EXTRA_SUBJECT, "BLE Full Probe: ${lastProbeReport.deviceFingerprint}")
                                    putExtra(Intent.EXTRA_TEXT, lastProbeReport.summaryMarkdown)
                                }
                                runCatching {
                                    context.startActivity(Intent.createChooser(sendIntent, "Share Full Diagnostic Probe"))
                                }
                            },
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("probe_share_button")
                        ) {
                            Icon(Icons.Outlined.Share, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Share", maxLines = 1)
                        }
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(
                            onClick = {
                                saveJsonLauncher.launch("${lastProbeReport.runId}.json")
                            },
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("probe_save_json_button")
                        ) {
                            Icon(Icons.Outlined.SaveAlt, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Save JSON", maxLines = 1)
                        }
                        OutlinedButton(
                            onClick = {
                                saveMdLauncher.launch("${lastProbeReport.runId}.md")
                            },
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("probe_save_md_button")
                        ) {
                            Icon(Icons.Outlined.SaveAlt, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Save .md", maxLines = 1)
                        }
                    }
                }
            }
        }
    }

    // 1. Local Read-Only E910 GATT Inspector
    item(key = "diag_gatt_inspector") {
        Card(
            shape = MaterialTheme.shapes.large,
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLowest)
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text("Local GATT Discovery Inspector", style = MaterialTheme.typography.titleMedium)
                Text(
                    text = "E910 GATT & ECG capabilities are to be discovered, not confirmed. Standard SIG services are labeled automatically; unknown UUIDs stay marked Unknown / Vendor-Specific.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                if (discoveredServices.isEmpty()) {
                    Text(
                        text = "No live GATT table loaded yet. Go to Sources → Scan & Probe while near your band.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                } else {
                    discoveredServices.forEach { svc ->
                        Surface(
                            color = MaterialTheme.colorScheme.surfaceContainerLow,
                            shape = MaterialTheme.shapes.medium,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = svc.label,
                                        style = MaterialTheme.typography.labelLarge,
                                        modifier = Modifier.weight(1f)
                                    )
                                    Surface(
                                        color = if (svc.isStandardSig) HealthCoachColors.semantic.rawSignalBg else HealthCoachColors.semantic.cautionBg,
                                        shape = RoundedCornerShape(50.dp)
                                    ) {
                                        Text(
                                            text = if (svc.isStandardSig) "SIG" else "Unknown",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = if (svc.isStandardSig) HealthCoachColors.semantic.rawSignalFg else HealthCoachColors.semantic.cautionFg,
                                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                                        )
                                    }
                                }
                                Text(
                                    text = svc.shortUuid,
                                    style = MaterialTheme.typography.labelSmall,
                                    fontFamily = FontFamily.Monospace,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                svc.characteristics.forEach { ch ->
                                    Column(
                                        modifier = Modifier.padding(start = 8.dp, top = 4.dp),
                                        verticalArrangement = Arrangement.spacedBy(2.dp)
                                    ) {
                                        Text(
                                            text = "• ${ch.shortUuid} — ${ch.label} [${ch.propertiesText}]",
                                            style = MaterialTheme.typography.labelSmall,
                                            fontFamily = FontFamily.Monospace
                                        )
                                        Text(
                                            text = "  status=${ch.readStatus} • ${ch.byteLength}B${if (ch.hasCccd) " • CCCD" else ""}${if (ch.decodedHint.isNotBlank()) " • ${ch.decodedHint}" else ""}",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                        if (ch.sampleHex.isNotBlank()) {
                                            Text(
                                                text = "  hex: ${ch.sampleHex}",
                                                style = MaterialTheme.typography.labelSmall,
                                                fontFamily = FontFamily.Monospace,
                                                color = MaterialTheme.colorScheme.primary
                                            )
                                        }
                                        ch.descriptors.forEach { d ->
                                            Text(
                                                text = "  desc ${d.shortUuid} (${d.label}): ${d.readStatus}${if (d.valueText.isNotBlank()) " → ${d.valueText}" else if (d.valueHex.isNotBlank()) " [${d.valueHex}]" else ""}",
                                                style = MaterialTheme.typography.labelSmall,
                                                fontFamily = FontFamily.Monospace,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                        if ((ch.canNotify || ch.canIndicate) && ch.hasCccd) {
                                            OutlinedButton(
                                                onClick = { devicesVm.subscribeNotifications(svc.uuid, ch.uuid) },
                                                modifier = Modifier.height(48.dp)
                                            ) {
                                                Text("Listen Notify")
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    // 2. Gated Experimental Raw Write Sandbox (Off by Default)
    item(key = "diag_write_sandbox") {
        val writableChars = discoveredServices.flatMap { s ->
            s.characteristics.filter { it.canWrite }.map { s.uuid to it }
        }
        var hexInput by remember { mutableStateOf("") }
        var selectedIdx by remember { mutableStateOf(0) }

        Card(
            shape = MaterialTheme.shapes.large,
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Experimental Write Sandbox", style = MaterialTheme.typography.titleSmall)
                        Text(
                            text = "Locked off by default. Manual hex writes could reset or disconnect the band.",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(
                        checked = writeSandboxUnlocked,
                        onCheckedChange = { devicesVm.setWriteSandboxUnlocked(it) },
                        modifier = Modifier.testTag("write_sandbox_toggle")
                    )
                }

                if (writeSandboxUnlocked) {
                    if (writableChars.isEmpty()) {
                        Text(
                            text = "No writable characteristics discovered yet.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    } else {
                        val safeSelectedIdx = selectedIdx.coerceIn(0, (writableChars.size - 1).coerceAtLeast(0))
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            writableChars.forEachIndexed { idx, (_, ch) ->
                                FilterChip(
                                    selected = safeSelectedIdx == idx,
                                    onClick = { selectedIdx = idx },
                                    label = { Text(ch.shortUuid, fontFamily = FontFamily.Monospace) }
                                )
                            }
                        }
                        OutlinedTextField(
                            value = hexInput,
                            onValueChange = { hexInput = it },
                            label = { Text("Raw hex frame (e.g. A0 01)") },
                            singleLine = true,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("write_sandbox_hex_input")
                        )
                        Button(
                            onClick = {
                                val target = writableChars.getOrNull(safeSelectedIdx) ?: return@Button
                                devicesVm.sendExperimentalWrite(target.first, target.second.uuid, hexInput)
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                                .testTag("write_sandbox_send_button")
                        ) {
                            Text("Send Manual Hex Write")
                        }
                    }
                }
            }
        }
    }

    // 3. Privacy-Gated Diagnostic Report & AI Review Builder
    item(key = "diag_report_builder") {
        val context = LocalContext.current
        var focusQuestion by remember { mutableStateOf("") }

        Card(
            shape = MaterialTheme.shapes.large,
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLowest)
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Outlined.BugReport, contentDescription = "Diagnostic report", tint = MaterialTheme.colorScheme.primary)
                    Spacer(Modifier.width(8.dp))
                    Text("Diagnostic Report & AI Review", style = MaterialTheme.typography.titleMedium)
                }
                Text(
                    text = "You control what leaves this screen. Defaults to Structure & Telemetry Only (zero health readings, notes, email, or raw MAC).",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    RedactionLevel.entries.forEach { level ->
                        FilterChip(
                            selected = selectedRedaction == level,
                            onClick = { devicesVm.setRedactionLevel(level) },
                            label = { Text(level.label, maxLines = 1) },
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("redaction_${level.name}")
                        )
                        if (selectedRedaction == level) {
                            Text(
                                text = level.summary,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.padding(start = 8.dp)
                            )
                        }
                    }
                }

                OutlinedButton(
                    onClick = { devicesVm.refreshDiagnosticPreview() },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .testTag("diag_build_preview_button")
                ) {
                    Text(if (bundlePreview == null) "Generate Exact Preview" else "Refresh Preview")
                }

                if (bundlePreview != null) {
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        shape = MaterialTheme.shapes.small,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text(
                                text = "Preview (${bundlePreview.redactionLevel.name} • ${bundlePreview.eventCount} events)",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = bundlePreview.jsonText.take(1200) + if (bundlePreview.jsonText.length > 1200) "\n… (truncated in preview)" else "",
                                style = MaterialTheme.typography.labelSmall,
                                fontFamily = FontFamily.Monospace
                            )
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(
                            onClick = {
                                val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                                cm?.setPrimaryClip(ClipData.newPlainText(bundlePreview.title, bundlePreview.markdownText))
                                onShowMessage("Copied redacted diagnostic bundle to clipboard.")
                            },
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("diag_copy_bundle_button")
                        ) {
                            Icon(Icons.Outlined.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Copy", maxLines = 1)
                        }
                        OutlinedButton(
                            onClick = {
                                devicesVm.saveBundleLocallyOnly()
                                val sendIntent = Intent(Intent.ACTION_SEND).apply {
                                    type = "text/markdown"
                                    putExtra(Intent.EXTRA_SUBJECT, bundlePreview.title)
                                    putExtra(Intent.EXTRA_TEXT, bundlePreview.markdownText)
                                }
                                runCatching {
                                    context.startActivity(Intent.createChooser(sendIntent, "Export Diagnostic Bundle"))
                                }
                            },
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("diag_export_bundle_button")
                        ) {
                            Icon(Icons.Outlined.Share, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Share", maxLines = 1)
                        }
                        OutlinedButton(
                            onClick = { devicesVm.saveBundleLocallyOnly() },
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("diag_save_local_button")
                        ) {
                            Text("Save", maxLines = 1)
                        }
                    }

                    OutlinedTextField(
                        value = focusQuestion,
                        onValueChange = { focusQuestion = it },
                        label = { Text("Optional engineering question (e.g. why did GATT 133 happen?)") },
                        modifier = Modifier.fillMaxWidth(),
                        maxLines = 2
                    )

                    Button(
                        onClick = { devicesVm.saveAndReviewWithDiagnosticAi(focusQuestion) },
                        enabled = diagAiState !is DiagAiState.Reviewing,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("diag_ai_review_button")
                    ) {
                        if (diagAiState is DiagAiState.Reviewing) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(18.dp),
                                strokeWidth = 2.dp,
                                color = MaterialTheme.colorScheme.onPrimary
                            )
                            Spacer(Modifier.width(8.dp))
                            Text("Reviewing Engineering Bundle…")
                        } else {
                            Text("Review with Diagnostic AI")
                        }
                    }
                }

                when (diagAiState) {
                    is DiagAiState.Success -> {
                        Surface(
                            color = HealthCoachColors.semantic.rawSignalBg,
                            shape = MaterialTheme.shapes.medium,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.padding(14.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Text(
                                    text = "Diagnostic AI Engineering Feedback (Not Health Advice)",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = HealthCoachColors.semantic.rawSignalFg,
                                    fontWeight = FontWeight.Bold
                                )
                                Text(
                                    text = diagAiState.text,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = HealthCoachColors.semantic.rawSignalFg
                                )
                            }
                        }
                    }
                    is DiagAiState.Error -> {
                        Text(
                            text = diagAiState.message,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error
                        )
                    }
                    else -> Unit
                }
            }
        }
    }

    // 4. Filterable Sync & Mapping Telemetry Timeline
    item(key = "diag_timeline_header") {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "Telemetry Timeline (${diagnosticEvents.size})",
                style = MaterialTheme.typography.titleSmall
            )
            if (diagnosticEvents.isNotEmpty()) {
                IconButton(
                    onClick = { devicesVm.clearDiagnosticLogs() },
                    modifier = Modifier.testTag("diag_clear_logs_button")
                ) {
                    Icon(Icons.Outlined.DeleteOutline, contentDescription = "Clear diagnostic logs")
                }
            }
        }
    }

    if (diagnosticEvents.isEmpty()) {
        item(key = "diag_events_empty") {
            Text(
                text = "No diagnostic events logged yet. Run a BLE scan, Health Connect sync, or CSV folder check to populate live telemetry.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    } else {
        items(diagnosticEvents.take(40), key = { it.eventId }) { evt ->
            Surface(
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                shape = MaterialTheme.shapes.small,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(10.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = "[${evt.severity}] ${DiagnosticSubsystem.fromRaw(evt.subsystem).label}/${evt.eventCode}",
                            style = MaterialTheme.typography.labelSmall,
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.SemiBold,
                            color = when (evt.severity) {
                                "ERROR" -> MaterialTheme.colorScheme.error
                                "WARN" -> HealthCoachColors.semantic.cautionFg
                                else -> MaterialTheme.colorScheme.primary
                            }
                        )
                        Text(
                            text = HealthRepository.formatEpoch(evt.occurredAtEpochMs),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Text(
                        text = evt.message,
                        style = MaterialTheme.typography.bodySmall
                    )
                    if (evt.sampleHex.isNotBlank()) {
                        Text(
                            text = "hex: ${evt.sampleHex}",
                            style = MaterialTheme.typography.labelSmall,
                            fontFamily = FontFamily.Monospace,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
    }

    if (diagnosticReports.isNotEmpty()) {
        item(key = "diag_saved_reports_header") {
            Text(
                text = "Saved Diagnostic Reports (${diagnosticReports.size})",
                style = MaterialTheme.typography.titleSmall,
                modifier = Modifier.padding(top = 8.dp)
            )
        }
        items(diagnosticReports.take(10), key = { it.reportId }) { rep ->
            Surface(
                color = MaterialTheme.colorScheme.surfaceContainerLowest,
                shape = MaterialTheme.shapes.small,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(rep.title, style = MaterialTheme.typography.labelLarge)
                    Text(
                        text = "${HealthRepository.formatEpoch(rep.generatedAtEpochMs)} • Tier: ${rep.redactionLevel} • ${if (rep.aiReviewText.isNotBlank()) "AI reviewed" else "Bundle only"}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}
