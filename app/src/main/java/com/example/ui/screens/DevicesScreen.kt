package com.example.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CloudSync
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.DueDiligenceQuestion
import com.example.data.DueDiligenceState
import com.example.data.DueDiligenceStatus
import com.example.data.E910ReferenceData
import com.example.data.ProtocolComparisonRow
import com.example.ui.DataUiState
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.ui.DevicesViewModel
import com.example.ui.components.CautionBanner
import com.example.ui.components.SectionHeader
import com.example.ui.theme.HealthCoachColors

@Composable
fun DevicesScreen(
    devicesVm: DevicesViewModel,
    dueDiligenceState: DataUiState<List<DueDiligenceState>>,
    userEmail: String?,
    databaseId: String,
    onUpdateItem: (DueDiligenceQuestion, DueDiligenceStatus, String, String) -> Unit,
    onSignOut: () -> Unit,
    onShowMessage: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    var selectedSubTab by remember { mutableIntStateOf(0) }
    var refSubMode by remember { mutableIntStateOf(0) }
    var editingQuestion by remember { mutableStateOf<DueDiligenceQuestion?>(null) }

    val bleState by devicesVm.bleConnectionState.collectAsStateWithLifecycle()
    val scannedDevices by devicesVm.scannedDevices.collectAsStateWithLifecycle()
    val allScannedDevices by devicesVm.allScannedDevices.collectAsStateWithLifecycle()
    val bondedDevices by devicesVm.bondedDevices.collectAsStateWithLifecycle()
    val scanFilterMode by devicesVm.scanFilterMode.collectAsStateWithLifecycle()
    val targetMacFilter by devicesVm.targetMacFilter.collectAsStateWithLifecycle()
    val bondStatusMessage by devicesVm.bondStatusMessage.collectAsStateWithLifecycle()
    val discoveredServices by devicesVm.discoveredServices.collectAsStateWithLifecycle()
    val activeCapture by devicesVm.activeCapture.collectAsStateWithLifecycle()
    val probeProgress by devicesVm.probeProgress.collectAsStateWithLifecycle()
    val lastProbeReport by devicesVm.lastProbeReport.collectAsStateWithLifecycle()
    val rawCaptures by devicesVm.rawCaptures.collectAsStateWithLifecycle()
    val diagnosticEvents by devicesVm.diagnosticEvents.collectAsStateWithLifecycle()
    val diagnosticReports by devicesVm.diagnosticReports.collectAsStateWithLifecycle()
    val savedBleName by devicesVm.savedBleName.collectAsStateWithLifecycle()
    val hcStatus by devicesVm.hcStatus.collectAsStateWithLifecycle()
    val savedSafUri by devicesVm.savedSafFolderUri.collectAsStateWithLifecycle()
    val syncIntervalHours by devicesVm.syncIntervalHours.collectAsStateWithLifecycle()
    val isSyncing by devicesVm.isSyncing.collectAsStateWithLifecycle()
    val pendingQueueCount by devicesVm.pendingQueueCount.collectAsStateWithLifecycle()
    val lastSyncSummary by devicesVm.lastSyncSummary.collectAsStateWithLifecycle()
    val selectedRedaction by devicesVm.selectedRedaction.collectAsStateWithLifecycle()
    val bundlePreview by devicesVm.bundlePreview.collectAsStateWithLifecycle()
    val diagAiState by devicesVm.diagAiState.collectAsStateWithLifecycle()
    val writeSandboxUnlocked by devicesVm.writeSandboxUnlocked.collectAsStateWithLifecycle()
    val remoteBridgeState by devicesVm.remoteBridgeState.collectAsStateWithLifecycle()
    val statusBanner by devicesVm.statusBanner.collectAsStateWithLifecycle()
    val lifecycleOwner = LocalLifecycleOwner.current

    // Strictly bind remote MCP bridge listener to Diag tab visibility AND foreground lifecycle
    DisposableEffect(selectedSubTab, lifecycleOwner) {
        val isDiagTab = selectedSubTab == 2
        val updateVisibility = {
            val isResumed = lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)
            devicesVm.setDiagnosticsScreenVisible(isDiagTab && isResumed)
        }
        updateVisibility()
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START, Lifecycle.Event.ON_RESUME -> updateVisibility()
                Lifecycle.Event.ON_PAUSE, Lifecycle.Event.ON_STOP -> devicesVm.setDiagnosticsScreenVisible(false)
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            devicesVm.setDiagnosticsScreenVisible(false)
        }
    }

    LaunchedEffect(statusBanner) {
        statusBanner?.let {
            onShowMessage(it)
            devicesVm.clearStatusBanner()
        }
    }
    LaunchedEffect(bondStatusMessage) {
        bondStatusMessage?.let {
            onShowMessage(it)
            devicesVm.clearBondStatusMessage()
        }
    }

    val savedItems = (dueDiligenceState as? DataUiState.Success)?.data.orEmpty()
    val stateByNumber = remember(savedItems) {
        savedItems.associateBy { it.itemNumber.toInt() }
    }
    val verifiedCount = E910ReferenceData.checklistQuestions.count { q ->
        stateByNumber[q.number]?.statusEnum == DueDiligenceStatus.VERIFIED
    }
    val blockerCount = E910ReferenceData.checklistQuestions.count { q ->
        stateByNumber[q.number]?.statusEnum == DueDiligenceStatus.BLOCKER
    }
    val totalCount = E910ReferenceData.checklistQuestions.size

    Column(modifier = modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            SectionHeader(
                title = "Devices & Diagnostics",
                subtitle = "Sources, raw captures, local E910 diagnostics, and supplier reference"
            )
            SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                val labels = listOf("Sources", "Captures", "Diag", "Ref")
                val tags = listOf("devices_tab_sources", "devices_tab_captures", "devices_tab_diagnostics", "devices_tab_reference")
                labels.forEachIndexed { idx, label ->
                    SegmentedButton(
                        selected = selectedSubTab == idx,
                        onClick = { selectedSubTab = idx },
                        shape = SegmentedButtonDefaults.itemShape(idx, labels.size),
                        modifier = Modifier.testTag(tags[idx])
                    ) {
                        Text(label, maxLines = 1)
                    }
                }
            }
        }

        LazyColumn(
            modifier = Modifier.weight(1f),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            if (selectedSubTab != 2) {
                item(key = "e910_status_banner") {
                    CautionBanner(
                        title = stringResource(R.string.e910_status_title),
                        body = stringResource(R.string.e910_status_summary),
                        icon = Icons.Outlined.Shield
                    )
                }
            }

            when (selectedSubTab) {
                0 -> devicesSourcesContent(
                    devicesVm = devicesVm,
                    bleState = bleState,
                    scannedDevices = scannedDevices,
                    totalScannedCount = allScannedDevices.size,
                    bondedDevices = bondedDevices,
                    scanFilterMode = scanFilterMode,
                    targetMacFilter = targetMacFilter,
                    savedBleName = savedBleName,
                    hcStatus = hcStatus,
                    savedSafUri = savedSafUri,
                    syncIntervalHours = syncIntervalHours,
                    isSyncing = isSyncing,
                    pendingQueueCount = pendingQueueCount,
                    lastSyncSummary = lastSyncSummary,
                    userEmail = userEmail,
                    databaseId = databaseId,
                    onSignOut = onSignOut,
                    onOpenDiagnosticsAndProbe = {
                        selectedSubTab = 2
                        devicesVm.runFullDiagnosticProbe(listenWindowSec = 10)
                    }
                )

                1 -> devicesCapturesContent(
                    devicesVm = devicesVm,
                    bleState = bleState,
                    activeCapture = activeCapture,
                    rawCaptures = rawCaptures
                )

                2 -> devicesDiagnosticsContent(
                    devicesVm = devicesVm,
                    bleState = bleState,
                    remoteBridgeState = remoteBridgeState,
                    probeProgress = probeProgress,
                    lastProbeReport = lastProbeReport,
                    discoveredServices = discoveredServices,
                    diagnosticEvents = diagnosticEvents,
                    diagnosticReports = diagnosticReports,
                    selectedRedaction = selectedRedaction,
                    bundlePreview = bundlePreview,
                    diagAiState = diagAiState,
                    writeSandboxUnlocked = writeSandboxUnlocked,
                    onShowMessage = onShowMessage
                )

                else -> {
                    item(key = "ref_mode_switch") {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            FilterChip(
                                selected = refSubMode == 0,
                                onClick = { refSubMode = 0 },
                                label = { Text("Checklist ($verifiedCount/$totalCount)") },
                                modifier = Modifier.testTag("devices_tab_checklist")
                            )
                            FilterChip(
                                selected = refSubMode == 1,
                                onClick = { refSubMode = 1 },
                                label = { Text("Protocol Ref") },
                                modifier = Modifier.testTag("devices_tab_protocol")
                            )
                        }
                    }

                    if (refSubMode == 0) {
                        item(key = "dd_readiness_card") {
                            Card(
                                shape = MaterialTheme.shapes.large,
                                colors = CardDefaults.cardColors(
                                    containerColor = MaterialTheme.colorScheme.surfaceContainerLow
                                )
                            ) {
                                Column(
                                    modifier = Modifier.padding(16.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Text("Supplier Readiness", style = MaterialTheme.typography.titleSmall)
                                        Text(
                                            "$verifiedCount / $totalCount verified",
                                            style = MaterialTheme.typography.labelMedium,
                                            color = MaterialTheme.colorScheme.primary
                                        )
                                    }
                                    LinearProgressIndicator(
                                        progress = { if (totalCount > 0) verifiedCount.toFloat() / totalCount else 0f },
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(8.dp)
                                    )
                                    if (blockerCount > 0) {
                                        Text(
                                            "$blockerCount open blocker(s) logged.",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.error
                                        )
                                    }
                                    Text(
                                        E910ReferenceData.decisionRuleSummary,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }

                        items(E910ReferenceData.checklistQuestions, key = { it.number }) { q ->
                            ChecklistItemCard(
                                question = q,
                                state = stateByNumber[q.number],
                                onClick = { editingQuestion = q }
                            )
                        }
                    } else {
                        item(key = "protocol_scope_card") {
                            Card(
                                shape = MaterialTheme.shapes.large,
                                colors = CardDefaults.cardColors(
                                    containerColor = MaterialTheme.colorScheme.surfaceContainerLow
                                )
                            ) {
                                Column(
                                    modifier = Modifier.padding(16.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Text("Reference Document Scope", style = MaterialTheme.typography.titleSmall)
                                    Text(
                                        "The Veepoo SDK and MQTT V1.16 documents come from a different named manufacturer (Shenzhen Weiyipo Tech) and are used strictly as risk-review references — NOT proof of E910 hardware or firmware behavior.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }

                        items(E910ReferenceData.comparisonRows, key = { it.dimension }) { row ->
                            ProtocolComparisonCard(row = row)
                        }

                        item(key = "reviewed_attachments") {
                            Card(
                                shape = MaterialTheme.shapes.medium,
                                colors = CardDefaults.cardColors(
                                    containerColor = MaterialTheme.colorScheme.surfaceContainerLowest
                                )
                            ) {
                                Column(
                                    modifier = Modifier.padding(14.dp),
                                    verticalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Text("Reviewed Attachments", style = MaterialTheme.typography.titleSmall)
                                    E910ReferenceData.referenceSources.forEach { src ->
                                        Text("• $src", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
                                }
                            }
                        }
                    }
                }
            }

            item { Spacer(Modifier.height(14.dp)) }
        }
    }

    editingQuestion?.let { q ->
        val existing = stateByNumber[q.number]
        EditDueDiligenceDialog(
            question = q,
            initialStatus = existing?.statusEnum ?: DueDiligenceStatus.NOT_ASKED,
            initialNote = existing?.answerNote.orEmpty(),
            initialEvidence = existing?.evidenceRef.orEmpty(),
            onDismiss = { editingQuestion = null },
            onSave = { status, note, ref ->
                onUpdateItem(q, status, note, ref)
                editingQuestion = null
            }
        )
    }
}

@Composable
private fun ChecklistItemCard(
    question: DueDiligenceQuestion,
    state: DueDiligenceState?,
    onClick: () -> Unit
) {
    val status = state?.statusEnum ?: DueDiligenceStatus.NOT_ASKED
    val sem = HealthCoachColors.semantic
    val (bg, fg) = when (status) {
        DueDiligenceStatus.VERIFIED -> sem.userObservationBg to sem.userObservationFg
        DueDiligenceStatus.ANSWERED -> sem.rawSignalBg to sem.rawSignalFg
        DueDiligenceStatus.ASKED -> sem.cautionBg to sem.cautionFg
        DueDiligenceStatus.BLOCKER -> MaterialTheme.colorScheme.errorContainer to MaterialTheme.colorScheme.onErrorContainer
        DueDiligenceStatus.NOT_ASKED -> MaterialTheme.colorScheme.surfaceContainerHigh to MaterialTheme.colorScheme.onSurfaceVariant
    }

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .testTag("dd_item_${question.number}"),
        shape = MaterialTheme.shapes.medium,
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLowest
        )
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "#${question.number} • ${question.category}${if (question.requiredForGate) " (Gate)" else ""}",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f)
                )
                Surface(color = bg, shape = RoundedCornerShape(50.dp)) {
                    Text(
                        text = status.label,
                        style = MaterialTheme.typography.labelSmall,
                        color = fg,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(horizontal = 9.dp, vertical = 3.dp)
                    )
                }
            }
            Text(
                text = question.question,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface
            )
            if (!state?.answerNote.isNullOrBlank()) {
                Text(
                    text = "Note: ${state?.answerNote}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary
                )
            }
            if (!state?.evidenceRef.isNullOrBlank()) {
                Text(
                    text = "Evidence: ${state?.evidenceRef}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun ProtocolComparisonCard(row: ProtocolComparisonRow) {
    val sem = HealthCoachColors.semantic
    Card(
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLowest
        )
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(row.dimension, style = MaterialTheme.typography.titleMedium)
            LabeledRow("Quick Manual", row.quickManual)
            LabeledRow("Veepoo SDK Ref", row.veepooSdkNote)
            LabeledRow("Veepoo MQTT V1.16", row.veepooMqttNote)
            if (!row.riskFlag.isNullOrBlank()) {
                Surface(
                    color = sem.cautionBg,
                    shape = MaterialTheme.shapes.small,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            Icons.Outlined.WarningAmber,
                            contentDescription = "Risk flag",
                            tint = sem.cautionFg,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = row.riskFlag,
                            style = MaterialTheme.typography.labelSmall,
                            color = sem.cautionFg
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun LabeledRow(label: String, text: String) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
        Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurface)
    }
}

@Composable
private fun EditDueDiligenceDialog(
    question: DueDiligenceQuestion,
    initialStatus: DueDiligenceStatus,
    initialNote: String,
    initialEvidence: String,
    onDismiss: () -> Unit,
    onSave: (DueDiligenceStatus, String, String) -> Unit
) {
    var status by remember { mutableStateOf(initialStatus) }
    var note by remember { mutableStateOf(initialNote) }
    var evidence by remember { mutableStateOf(initialEvidence) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Item #${question.number}: ${question.category}") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(question.question, style = MaterialTheme.typography.bodySmall)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    DueDiligenceStatus.entries.forEach { st ->
                        FilterChip(
                            selected = status == st,
                            onClick = { status = st },
                            label = { Text(st.label) }
                        )
                    }
                }
                OutlinedTextField(
                    value = note,
                    onValueChange = { note = it },
                    label = { Text("Supplier response / review note") },
                    modifier = Modifier.fillMaxWidth().testTag("dd_note_input"),
                    maxLines = 4
                )
                OutlinedTextField(
                    value = evidence,
                    onValueChange = { evidence = it },
                    label = { Text("Evidence ref (email date, SHA-256, doc)") },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { onSave(status, note, evidence) },
                modifier = Modifier.testTag("dd_save_button")
            ) {
                Text("Save")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}
