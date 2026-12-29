package com.example.ui.screens

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Bluetooth
import androidx.compose.material.icons.outlined.CloudSync
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.HealthAndSafety
import androidx.compose.material.icons.outlined.Sync
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.health.connect.client.PermissionController
import com.example.R
import com.example.core.BleConnectionState
import com.example.core.BleGattManager
import androidx.compose.material.icons.outlined.BugReport
import androidx.compose.material.icons.outlined.Link
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.TextButton
import com.example.core.BleFilterHelper
import com.example.core.BleScanFilterMode
import com.example.core.HealthConnectStatus
import com.example.core.ScannedBleDevice
import com.example.ui.DevicesViewModel
import com.example.ui.theme.HealthCoachColors

fun LazyListScope.devicesSourcesContent(
    devicesVm: DevicesViewModel,
    bleState: BleConnectionState,
    scannedDevices: List<ScannedBleDevice>,
    totalScannedCount: Int,
    bondedDevices: List<ScannedBleDevice>,
    scanFilterMode: BleScanFilterMode,
    targetMacFilter: String,
    savedBleName: String?,
    hcStatus: HealthConnectStatus,
    savedSafUri: String?,
    syncIntervalHours: Long,
    isSyncing: Boolean,
    pendingQueueCount: Int,
    lastSyncSummary: String?,
    userEmail: String?,
    databaseId: String,
    onSignOut: () -> Unit,
    onOpenDiagnosticsAndProbe: () -> Unit
) {
    item(key = "sync_overview_card") {
        val blePermLauncher = rememberLauncherForActivityResult(
            contract = ActivityResultContracts.RequestMultiplePermissions()
        ) { results ->
            if (results.values.all { it }) {
                devicesVm.startBleScan()
            }
        }
        val hcPermLauncher = rememberLauncherForActivityResult(
            contract = PermissionController.createRequestPermissionResultContract()
        ) {
            devicesVm.refreshHealthConnectStatus()
        }
        val safFolderLauncher = rememberLauncherForActivityResult(
            contract = ActivityResultContracts.OpenDocumentTree()
        ) { uri ->
            uri?.let { devicesVm.onSafFolderPicked(it) }
        }

        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            // Sync Hub Card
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
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Outlined.Sync, contentDescription = "Sync status", tint = MaterialTheme.colorScheme.primary)
                            Spacer(Modifier.width(8.dp))
                            Text("Data Pipeline Sync", style = MaterialTheme.typography.titleMedium)
                        }
                        Surface(
                            color = if (pendingQueueCount == 0) HealthCoachColors.semantic.userObservationBg else HealthCoachColors.semantic.cautionBg,
                            shape = RoundedCornerShape(50.dp)
                        ) {
                            Text(
                                text = if (pendingQueueCount == 0) "Up to date" else "$pendingQueueCount queued",
                                style = MaterialTheme.typography.labelSmall,
                                color = if (pendingQueueCount == 0) HealthCoachColors.semantic.userObservationFg else HealthCoachColors.semantic.cautionFg,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp)
                            )
                        }
                    }

                    Text(
                        text = lastSyncSummary ?: "Offline-first Room queue buffers raw captures and parsed records before syncing to your cloud vault.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("Auto:", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        listOf(1L, 3L, 6L, 12L).forEach { hrs ->
                            FilterChip(
                                selected = syncIntervalHours == hrs,
                                onClick = { devicesVm.setSyncInterval(hrs) },
                                label = { Text("${hrs}h") },
                                modifier = Modifier.testTag("sync_interval_${hrs}h")
                            )
                        }
                    }

                    Button(
                        onClick = { devicesVm.syncAllNow() },
                        enabled = !isSyncing,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("sync_all_now_button")
                    ) {
                        if (isSyncing) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(18.dp),
                                strokeWidth = 2.dp,
                                color = MaterialTheme.colorScheme.onPrimary
                            )
                            Spacer(Modifier.width(8.dp))
                            Text("Syncing…")
                        } else {
                            Icon(Icons.Outlined.CloudSync, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text("Sync All Now")
                        }
                    }
                }
            }

            // Source 1: Open GATT BLE Band (Targeted Filter + Pairing + Full Probe)
            Card(
                shape = MaterialTheme.shapes.large,
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Outlined.Bluetooth, contentDescription = "Bluetooth LE", tint = MaterialTheme.colorScheme.primary)
                        Spacer(Modifier.width(8.dp))
                        Text("Direct Bluetooth LE (E910 Discovery)", style = MaterialTheme.typography.titleMedium)
                    }
                    Text(
                        text = "E910 GATT and ECG capabilities are to be discovered, not confirmed. Target your band's MAC directly to cut through nearby Bluetooth noise.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    val macValid = BleFilterHelper.isValidMac(targetMacFilter)
                    OutlinedTextField(
                        value = targetMacFilter,
                        onValueChange = { devicesVm.setTargetMacFilter(it) },
                        label = { Text("Target Device MAC (e.g. 21:BE:96:99:46:B4)") },
                        singleLine = true,
                        isError = targetMacFilter.isNotBlank() && !macValid,
                        supportingText = {
                            if (targetMacFilter.isNotBlank() && !macValid) {
                                Text("Use 12 hex characters (AA:BB:CC:DD:EE:FF).")
                            } else if (BleFilterHelper.isTargetMacMatch(targetMacFilter, BleFilterHelper.DEFAULT_TARGET_MAC)) {
                                Text("Targeted to your E910 address.")
                            }
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("ble_target_mac_input")
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Button(
                            onClick = {
                                if (devicesVm.bleManager.hasBlePermissions()) {
                                    devicesVm.connectByMac(targetMacFilter, "E910 Band")
                                } else {
                                    blePermLauncher.launch(BleGattManager.requiredPermissions())
                                }
                            },
                            enabled = macValid,
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("ble_direct_connect_button")
                        ) {
                            Icon(Icons.Outlined.Link, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Connect MAC", maxLines = 1)
                        }
                        OutlinedButton(
                            onClick = {
                                if (devicesVm.bleManager.hasBlePermissions()) {
                                    devicesVm.pairDevice(targetMacFilter)
                                } else {
                                    blePermLauncher.launch(BleGattManager.requiredPermissions())
                                }
                            },
                            enabled = macValid,
                            modifier = Modifier
                                .weight(0.85f)
                                .height(48.dp)
                                .testTag("ble_pair_target_button")
                        ) {
                            Text("Pair Band", maxLines = 1)
                        }
                    }

                    val bleLabel = when (bleState) {
                        is BleConnectionState.Idle -> savedBleName?.let { "Saved: $it (Idle)" } ?: "Not connected"
                        is BleConnectionState.Scanning -> "Scanning… ($totalScannedCount seen, ${scannedDevices.size} matched)"
                        is BleConnectionState.Connecting -> "Connecting to ${bleState.label}…"
                        is BleConnectionState.Probing -> "Reading GATT services on ${bleState.label}…"
                        is BleConnectionState.Connected -> "Connected: ${bleState.fingerprint} • MTU ${bleState.mtu} • ${bleState.bondStateLabel}"
                        is BleConnectionState.Error -> bleState.message
                    }
                    Text(
                        text = bleLabel,
                        style = MaterialTheme.typography.labelMedium,
                        color = if (bleState is BleConnectionState.Error) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary
                    )

                    if (bleState is BleConnectionState.Connected) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Button(
                                onClick = onOpenDiagnosticsAndProbe,
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp)
                                    .testTag("sources_run_full_probe_button")
                            ) {
                                Icon(Icons.Outlined.BugReport, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Run Full Probe", maxLines = 1)
                            }
                            OutlinedButton(
                                onClick = { devicesVm.disconnectBle() },
                                modifier = Modifier
                                    .height(48.dp)
                                    .testTag("ble_disconnect_button")
                            ) {
                                Text("Disconnect")
                            }
                        }
                    }

                    // Scan Filter Chips
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        BleScanFilterMode.entries.forEach { mode ->
                            FilterChip(
                                selected = scanFilterMode == mode,
                                onClick = { devicesVm.setScanFilterMode(mode) },
                                label = { Text(mode.label, maxLines = 1) },
                                modifier = Modifier.testTag("ble_filter_${mode.name}")
                            )
                        }
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        OutlinedButton(
                            onClick = {
                                if (devicesVm.bleManager.hasBlePermissions()) {
                                    devicesVm.startBleScan()
                                } else {
                                    blePermLauncher.launch(BleGattManager.requiredPermissions())
                                }
                            },
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("ble_scan_button")
                        ) {
                            Text(if (bleState is BleConnectionState.Scanning) "Rescan" else "Filtered Scan")
                        }
                        if (bleState !is BleConnectionState.Connected && !savedBleName.isNullOrBlank()) {
                            OutlinedButton(
                                onClick = {
                                    if (devicesVm.bleManager.hasBlePermissions()) {
                                        devicesVm.reconnectSavedBand()
                                    } else {
                                        blePermLauncher.launch(BleGattManager.requiredPermissions())
                                    }
                                },
                                modifier = Modifier
                                    .height(48.dp)
                                    .testTag("ble_reconnect_button")
                            ) {
                                Text("Reconnect")
                            }
                        }
                    }

                    // Paired / Bonded Devices Shortcut List
                    if (bondedDevices.isNotEmpty()) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "Already Paired (${bondedDevices.size})",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            TextButton(onClick = { devicesVm.refreshBondedDevices() }) {
                                Text("Refresh")
                            }
                        }
                        bondedDevices.take(6).forEach { dev ->
                            val isTarget = BleFilterHelper.isTargetMacMatch(dev.address, targetMacFilter)
                            Surface(
                                color = if (isTarget) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerLowest,
                                shape = MaterialTheme.shapes.small,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { devicesVm.connectAndProbe(dev) }
                                    .testTag("ble_bonded_${dev.maskedFingerprint}")
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = if (isTarget) "${dev.name} ★ Target" else dev.name,
                                            style = MaterialTheme.typography.bodyMedium,
                                            fontWeight = FontWeight.SemiBold
                                        )
                                        Text(
                                            text = "${dev.address} • PAIRED",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    Text("Connect", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                                }
                            }
                        }
                    }

                    // Filtered Scan Results
                    if (scannedDevices.isNotEmpty()) {
                        Text(
                            text = "Matching Scan Results (${scannedDevices.size} of $totalScannedCount seen):",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        scannedDevices.take(12).forEach { dev ->
                            val isTarget = BleFilterHelper.isTargetMacMatch(dev.address, targetMacFilter)
                            Surface(
                                color = if (isTarget) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerLowest,
                                shape = MaterialTheme.shapes.small,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("ble_device_${dev.maskedFingerprint}")
                            ) {
                                Column(
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                    verticalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = if (isTarget) "${dev.name} ★ Target MAC" else dev.name,
                                                style = MaterialTheme.typography.bodyMedium,
                                                fontWeight = FontWeight.SemiBold
                                            )
                                            Text(
                                                text = "${dev.address} • ${dev.bondStateLabel} • ${dev.rssi} dBm",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                    }
                                    if (dev.advertisedServiceUuids.isNotEmpty()) {
                                        Text(
                                            text = "Adv UUIDs: ${dev.advertisedServiceUuids.take(3).joinToString(", ") { it.take(8).uppercase() }}",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    if (dev.manufacturerDataHex.isNotEmpty()) {
                                        Text(
                                            text = "Mfg: ${dev.manufacturerDataHex.first().take(36)}",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        OutlinedButton(
                                            onClick = { devicesVm.connectAndProbe(dev) },
                                            modifier = Modifier.height(48.dp)
                                        ) {
                                            Text("Connect & Probe")
                                        }
                                        if (!dev.isBonded) {
                                            TextButton(
                                                onClick = { devicesVm.pairDevice(dev.address) },
                                                modifier = Modifier.height(48.dp)
                                            ) {
                                                Text("Pair")
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    } else if (totalScannedCount > 0) {
                        Text(
                            text = "Saw $totalScannedCount nearby Bluetooth device(s), none matched '${scanFilterMode.label}'. Try switching to 'Bands / E910' or 'All Devices', or tap Connect MAC above.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            // Source 2: Health Connect
            Card(
                shape = MaterialTheme.shapes.large,
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Outlined.HealthAndSafety, contentDescription = "Health Connect", tint = MaterialTheme.colorScheme.primary)
                        Spacer(Modifier.width(8.dp))
                        Text("Health Connect (Scale & Vitals)", style = MaterialTheme.typography.titleMedium)
                    }
                    Text(
                        text = hcStatus.statusMessage,
                        style = MaterialTheme.typography.bodySmall,
                        color = if (hcStatus.hasPermissions) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        text = "Read-only differential sync for weight, body fat, heart rate, sleep, steps, SpO2, body temp, and blood glucose.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    OutlinedButton(
                        onClick = { hcPermLauncher.launch(devicesVm.hcSyncer.readPermissions) },
                        enabled = hcStatus.available,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("hc_connect_button")
                    ) {
                        Text(if (hcStatus.hasPermissions) "Manage Health Connect Access" else "Connect Health Connect")
                    }
                }
            }

            // Source 3: Dexcom G7 SAF Folder Auto-Import
            Card(
                shape = MaterialTheme.shapes.large,
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Outlined.FolderOpen, contentDescription = "Dexcom CSV folder", tint = MaterialTheme.colorScheme.primary)
                        Spacer(Modifier.width(8.dp))
                        Text("Dexcom G7 CSV Auto-Import", style = MaterialTheme.typography.titleMedium)
                    }
                    Text(
                        text = if (savedSafUri.isNullOrBlank()) {
                            "No folder selected yet. Uses Android's scoped folder picker (zero broad storage permissions)."
                        } else {
                            "Folder linked • SHA-256 deduplication active • Raw CSV bytes archived untouched."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    OutlinedButton(
                        onClick = { safFolderLauncher.launch(null) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("dexcom_folder_picker_button")
                    ) {
                        Text(if (savedSafUri.isNullOrBlank()) "Choose Dexcom Export Folder" else "Change Export Folder")
                    }
                }
            }

            // Portable Cloud Backend & Account
            Card(
                shape = MaterialTheme.shapes.large,
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLowest)
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text("Cloud Adapter & Account", style = MaterialTheme.typography.titleMedium)
                    Text(
                        text = "Backend: ${devicesVm.backendLabel}",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary
                    )
                    Text(
                        text = stringResource(R.string.web_companion_note),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        text = "Signed in: ${userEmail ?: "Google Account"}",
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = "DB ID: $databaseId",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(4.dp))
                    OutlinedButton(
                        onClick = onSignOut,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("devices_sign_out_button")
                    ) {
                        Text(stringResource(R.string.sign_out))
                    }
                }
            }
        }
    }
}
