package com.example.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.FiberManualRecord
import androidx.compose.material.icons.outlined.Stop
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.core.ActiveCaptureState
import com.example.core.BleConnectionState
import com.example.data.HealthRepository
import com.example.data.local.LocalRawCaptureEntity
import com.example.ui.DevicesViewModel
import com.example.ui.components.EmptyStateCard
import com.example.ui.theme.HealthCoachColors
import kotlinx.coroutines.delay

fun LazyListScope.devicesCapturesContent(
    devicesVm: DevicesViewModel,
    bleState: BleConnectionState,
    activeCapture: ActiveCaptureState?,
    rawCaptures: List<LocalRawCaptureEntity>
) {
    item(key = "exploratory_capture_controls") {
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
                    Text("Exploratory Captures", style = MaterialTheme.typography.titleMedium)
                    Surface(
                        color = HealthCoachColors.semantic.cautionBg,
                        shape = RoundedCornerShape(50.dp)
                    ) {
                        Text(
                            text = "To Be Discovered",
                            style = MaterialTheme.typography.labelSmall,
                            color = HealthCoachColors.semantic.cautionFg,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.padding(horizontal = 9.dp, vertical = 3.dp)
                        )
                    }
                }
                Text(
                    text = "E910 ECG and body-composition capabilities are to be discovered, not confirmed. Start a capture window while triggering a reading on the band to record any incoming raw notifications untouched (tagged Unvalidated).",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                if (activeCapture != null) {
                    var elapsedSec by remember(activeCapture.startedAtEpochMs) { mutableLongStateOf(0L) }
                    LaunchedEffect(activeCapture.startedAtEpochMs) {
                        while (true) {
                            elapsedSec = (System.currentTimeMillis() - activeCapture.startedAtEpochMs) / 1000L
                            delay(1000L)
                        }
                    }
                    Surface(
                        color = MaterialTheme.colorScheme.primaryContainer,
                        shape = MaterialTheme.shapes.medium,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Text(
                                text = "Recording: ${activeCapture.kind}",
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onPrimaryContainer
                            )
                            Text(
                                text = "${elapsedSec}s elapsed • ${activeCapture.packetCount} packet(s) • ${activeCapture.byteCount} byte(s)",
                                style = MaterialTheme.typography.labelMedium,
                                fontFamily = FontFamily.Monospace,
                                color = MaterialTheme.colorScheme.onPrimaryContainer
                            )
                        }
                    }
                    Button(
                        onClick = { devicesVm.stopCaptureAndSave() },
                        colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("capture_stop_button")
                    ) {
                        Icon(Icons.Outlined.Stop, contentDescription = null)
                        Spacer(Modifier.width(8.dp))
                        Text("Stop & Archive Raw Payload")
                    }
                } else {
                    val connected = bleState is BleConnectionState.Connected
                    if (!connected) {
                        Text(
                            text = "Connect a BLE device in Sources first to listen for notifications.",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Button(
                            onClick = { devicesVm.startCapture("ECG_CAPTURE") },
                            enabled = connected,
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("capture_start_ecg")
                        ) {
                            Icon(Icons.Outlined.FiberManualRecord, contentDescription = null)
                            Spacer(Modifier.width(6.dp))
                            Text("ECG Probe")
                        }
                        OutlinedButton(
                            onClick = { devicesVm.startCapture("BODY_COMP_CAPTURE") },
                            enabled = connected,
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("capture_start_body_comp")
                        ) {
                            Text("Body Comp")
                        }
                    }
                }
            }
        }
    }

    item(key = "captures_list_header") {
        Text(
            text = "Archived Raw Payloads (${rawCaptures.size})",
            style = MaterialTheme.typography.titleSmall,
            modifier = Modifier.padding(top = 4.dp)
        )
    }

    if (rawCaptures.isEmpty()) {
        item(key = "captures_empty") {
            EmptyStateCard(
                title = "No raw captures archived yet",
                body = "Imported Dexcom G7 CSV originals and exploratory BLE captures will appear here untouched with SHA-256 checksums and chunk counts."
            )
        }
    } else {
        items(rawCaptures, key = { it.captureId }) { cap ->
            Card(
                shape = MaterialTheme.shapes.medium,
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "${cap.captureKind} • ${cap.deviceFingerprint}",
                            style = MaterialTheme.typography.titleSmall
                        )
                        Surface(
                            color = if (cap.synced) HealthCoachColors.semantic.userObservationBg else HealthCoachColors.semantic.cautionBg,
                            shape = RoundedCornerShape(50.dp)
                        ) {
                            Text(
                                text = if (cap.synced) "Synced" else "Queued",
                                style = MaterialTheme.typography.labelSmall,
                                color = if (cap.synced) HealthCoachColors.semantic.userObservationFg else HealthCoachColors.semantic.cautionFg,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                            )
                        }
                    }
                    Text(
                        text = "${HealthRepository.formatEpoch(cap.startedAtEpochMs)} ${cap.timezoneOffset} • ${cap.byteLength} B (${cap.chunkCount} chunk${if (cap.chunkCount == 1) "" else "s"})",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        text = "sha256: ${cap.sha256.take(24)}… • parser=${cap.parserVersion}${if (cap.unvalidated) " • UNVALIDATED" else ""}",
                        style = MaterialTheme.typography.labelSmall,
                        fontFamily = FontFamily.Monospace,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}
