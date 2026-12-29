package com.example.ui.screens

import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.UploadFile
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.core.DexcomParseResult
import com.example.data.HealthCategory
import com.example.data.HealthRecord
import com.example.data.HealthRepository
import com.example.data.ImportBatch
import com.example.data.SourceType
import com.example.ui.DataUiState
import com.example.ui.components.EmptyStateCard
import com.example.ui.components.ProvenanceBadge
import com.example.ui.components.SectionHeader
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale

@Composable
fun JournalScreen(
    recordsState: DataUiState<List<HealthRecord>>,
    batchesState: DataUiState<List<ImportBatch>>,
    pendingCsvPreview: DexcomParseResult?,
    isImportingCsv: Boolean,
    onAddRecord: (
        category: HealthCategory,
        sourceType: SourceType,
        sourceName: String,
        title: String,
        numericValue: Double?,
        textValue: String?,
        unit: String,
        notes: String?,
        qualityNote: String?,
        unvalidated: Boolean
    ) -> Unit,
    onDeleteRecord: (String) -> Unit,
    onCsvSelected: (fileName: String, content: String) -> Unit,
    onConfirmCsvImport: () -> Unit,
    onDismissCsvPreview: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var selectedSourceFilter by remember { mutableStateOf<SourceType?>(null) }
    var showAddDialog by remember { mutableStateOf(false) }
    var pendingDeleteId by remember { mutableStateOf<String?>(null) }

    // Zero-permission Storage Access Framework picker for Dexcom G7 Clarity CSV files
    val csvLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri != null) {
            scope.launch {
                val (fileName, text) = withContext(Dispatchers.IO) {
                    val name = queryFileName(context.contentResolver, uri) ?: "Clarity_Export.csv"
                    val content = context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }.orEmpty()
                    name to content
                }
                onCsvSelected(fileName, text)
            }
        }
    }

    val allRecords = (recordsState as? DataUiState.Success)?.data.orEmpty()
    val filteredRecords = remember(allRecords, selectedSourceFilter) {
        if (selectedSourceFilter == null) allRecords
        else allRecords.filter { it.sourceTypeEnum == selectedSourceFilter }
    }
    val batches = (batchesState as? DataUiState.Success)?.data.orEmpty()

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            SectionHeader(
                title = "Journal & Imports",
                subtitle = "Log self-reports, labs, Vitafit readings, or Dexcom G7 CSV files"
            )
        }

        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Button(
                    onClick = { showAddDialog = true },
                    modifier = Modifier
                        .weight(1f)
                        .height(50.dp)
                        .testTag("journal_add_record_button"),
                    shape = MaterialTheme.shapes.medium
                ) {
                    Icon(Icons.Outlined.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Add Entry", maxLines = 1)
                }
                OutlinedButton(
                    onClick = { csvLauncher.launch(arrayOf("text/csv", "text/comma-separated-values", "text/plain", "*/*")) },
                    modifier = Modifier
                        .weight(1f)
                        .height(50.dp)
                        .testTag("import_dexcom_csv_button"),
                    shape = MaterialTheme.shapes.medium
                ) {
                    Icon(Icons.Outlined.UploadFile, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Dexcom CSV", maxLines = 1)
                }
            }
        }

        // Import batch history
        if (batches.isNotEmpty()) {
            item {
                Card(
                    shape = MaterialTheme.shapes.medium,
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surfaceContainerLow
                    )
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = "Imported Files (${batches.size})",
                            style = MaterialTheme.typography.titleSmall
                        )
                        batches.take(3).forEach { b ->
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(
                                    Icons.Outlined.Description,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.tertiary,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    text = "${b.fileName} — ${b.recordCount} rows (${b.unit}, ${b.dateRangeLabel})",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            }
        }

        // Provenance filter chips
        item {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                FilterChip(
                    selected = selectedSourceFilter == null,
                    onClick = { selectedSourceFilter = null },
                    label = { Text("All (${allRecords.size})") },
                    modifier = Modifier.testTag("filter_all_sources")
                )
                SourceType.entries.forEach { src ->
                    FilterChip(
                        selected = selectedSourceFilter == src,
                        onClick = { selectedSourceFilter = if (selectedSourceFilter == src) null else src },
                        label = { Text(src.shortLabel) },
                        modifier = Modifier.testTag("filter_source_${src.name.lowercase(Locale.ROOT)}")
                    )
                }
            }
        }

        when (recordsState) {
            is DataUiState.Loading -> item {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 24.dp),
                    contentAlignment = Alignment.Center
                ) {
                    CircularProgressIndicator()
                }
            }

            is DataUiState.Error -> item {
                EmptyStateCard(title = "Load error", body = recordsState.message)
            }

            is DataUiState.Success -> {
                if (filteredRecords.isEmpty()) {
                    item {
                        EmptyStateCard(
                            title = if (allRecords.isEmpty()) "No records yet" else "No matching records",
                            body = if (allRecords.isEmpty()) {
                                "Tap 'Add Entry' to log an observation, lab summary, or scale reading, or choose 'Dexcom CSV' to import a Clarity export file."
                            } else {
                                "Try selecting a different provenance filter."
                            }
                        )
                    }
                } else {
                    items(filteredRecords, key = { it.id }) { rec ->
                        JournalRecordCard(
                            record = rec,
                            onDelete = { pendingDeleteId = rec.id }
                        )
                    }
                }
            }
        }

        item { Spacer(Modifier.height(16.dp)) }
    }

    if (showAddDialog) {
        AddRecordDialog(
            onDismiss = { showAddDialog = false },
            onSave = { cat, src, srcName, title, numVal, txtVal, unit, notes, quality, unval ->
                onAddRecord(cat, src, srcName, title, numVal, txtVal, unit, notes, quality, unval)
                showAddDialog = false
            }
        )
    }

    if (pendingCsvPreview != null) {
        CsvPreviewDialog(
            preview = pendingCsvPreview,
            isImporting = isImportingCsv,
            onDismiss = onDismissCsvPreview,
            onConfirm = onConfirmCsvImport
        )
    }

    if (pendingDeleteId != null) {
        AlertDialog(
            onDismissRequest = { pendingDeleteId = null },
            title = { Text("Delete entry?") },
            text = { Text("This removes the record permanently from your cloud health journal.") },
            confirmButton = {
                Button(
                    onClick = {
                        pendingDeleteId?.let(onDeleteRecord)
                        pendingDeleteId = null
                    }
                ) {
                    Text("Delete")
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingDeleteId = null }) {
                    Text("Cancel")
                }
            }
        )
    }
}

@Composable
private fun JournalRecordCard(
    record: HealthRecord,
    onDelete: () -> Unit
) {
    Card(
        shape = MaterialTheme.shapes.medium,
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLowest
        )
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = record.title.ifBlank { record.categoryEnum.label },
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = "${record.categoryEnum.label} • ${record.sourceName}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                val displayVal = when {
                    record.numericValue != null -> {
                        val v = record.numericValue
                        val s = if (!v.isFinite()) {
                            "—"
                        } else if (v % 1.0 == 0.0 && kotlin.math.abs(v) < 1e15) {
                            v.toLong().toString()
                        } else {
                            String.format(Locale.US, "%.1f", v)
                        }
                        "$s ${record.unit}".trim()
                    }
                    !record.textValue.isNullOrBlank() -> "${record.textValue} ${record.unit}".trim()
                    else -> ""
                }
                if (displayVal.isNotEmpty()) {
                    Text(
                        text = displayVal,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
                IconButton(onClick = onDelete) {
                    Icon(
                        imageVector = Icons.Outlined.DeleteOutline,
                        contentDescription = "Delete record",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            ProvenanceBadge(sourceType = record.sourceTypeEnum, unvalidated = record.unvalidated)
            Text(
                text = "${HealthRepository.formatEpoch(record.recordedAtEpochMs)} • ${record.timezoneOffset}",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            if (!record.notes.isNullOrBlank()) {
                Text(
                    text = record.notes,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurface
                )
            }
            if (!record.qualityNote.isNullOrBlank()) {
                Text(
                    text = "Limitation: ${record.qualityNote}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun CsvPreviewDialog(
    preview: DexcomParseResult,
    isImporting: Boolean,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit
) {
    AlertDialog(
        onDismissRequest = { if (!isImporting) onDismiss() },
        title = { Text("Dexcom G7 CSV Preview") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("File: ${preview.fileName}", style = MaterialTheme.typography.titleSmall)
                if (preview.errorMessage != null) {
                    Surface(
                        color = MaterialTheme.colorScheme.errorContainer,
                        shape = MaterialTheme.shapes.small
                    ) {
                        Text(
                            text = preview.errorMessage,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                            modifier = Modifier.padding(10.dp)
                        )
                    }
                } else {
                    Text("Valid EGV readings: ${preview.readings.size}", style = MaterialTheme.typography.bodyMedium)
                    Text("Unit detected: ${preview.unit}", style = MaterialTheme.typography.bodySmall)
                    Text("Range: ${preview.dateRangeLabel}", style = MaterialTheme.typography.bodySmall)
                    Text("Timezone: ${preview.timezoneNote}", style = MaterialTheme.typography.bodySmall)
                    if (preview.skippedCount > 0) {
                        Text("Skipped rows: ${preview.skippedCount}", style = MaterialTheme.typography.bodySmall)
                    }
                    Text(
                        text = "Tagged as Device Processed Estimate (CGM). Not clinically re-calibrated.",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        },
        confirmButton = {
            if (preview.errorMessage == null && preview.readings.isNotEmpty()) {
                Button(
                    onClick = onConfirm,
                    enabled = !isImporting,
                    modifier = Modifier.testTag("confirm_csv_import_button")
                ) {
                    if (isImporting) {
                        CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                    } else {
                        Text("Import ${preview.readings.size}")
                    }
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, enabled = !isImporting) {
                Text(if (preview.errorMessage != null) "Close" else "Cancel")
            }
        }
    )
}

@Composable
private fun AddRecordDialog(
    onDismiss: () -> Unit,
    onSave: (
        HealthCategory, SourceType, String, String, Double?, String?, String, String?, String?, Boolean
    ) -> Unit
) {
    var category by remember { mutableStateOf(HealthCategory.WEIGHT) }
    var sourceType by remember { mutableStateOf(category.defaultSourceType) }
    var sourceName by remember { mutableStateOf("Vitafit Scale / Manual") }
    var title by remember { mutableStateOf("") }
    var valueText by remember { mutableStateOf("") }
    var unit by remember { mutableStateOf(category.defaultUnit) }
    var notes by remember { mutableStateOf("") }
    var qualityNote by remember { mutableStateOf("") }
    var unvalidated by remember { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Add Health Record") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text("Category", style = MaterialTheme.typography.labelMedium)
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    HealthCategory.entries.forEach { cat ->
                        FilterChip(
                            selected = category == cat,
                            onClick = {
                                category = cat
                                sourceType = cat.defaultSourceType
                                unit = cat.defaultUnit
                                sourceName = when (cat) {
                                    HealthCategory.WEIGHT -> "Vitafit Scale"
                                    HealthCategory.GLUCOSE -> "Dexcom G7"
                                    HealthCategory.LAB_RESULT -> "Blood Test / Clinical Doc"
                                    else -> "Manual Entry"
                                }
                            },
                            label = { Text(cat.label) }
                        )
                    }
                }
                Text("Provenance Type", style = MaterialTheme.typography.labelMedium)
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    SourceType.entries.forEach { src ->
                        FilterChip(
                            selected = sourceType == src,
                            onClick = { sourceType = src },
                            label = { Text(src.shortLabel) }
                        )
                    }
                }
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it },
                    label = { Text("Title (optional)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("record_title_input")
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = valueText,
                        onValueChange = { valueText = it },
                        label = { Text("Value") },
                        singleLine = true,
                        modifier = Modifier.weight(1f).testTag("record_value_input")
                    )
                    OutlinedTextField(
                        value = unit,
                        onValueChange = { unit = it },
                        label = { Text("Unit") },
                        singleLine = true,
                        modifier = Modifier.width(100.dp)
                    )
                }
                OutlinedTextField(
                    value = sourceName,
                    onValueChange = { sourceName = it },
                    label = { Text("Source name") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = notes,
                    onValueChange = { notes = it },
                    label = { Text("Context / food / symptoms") },
                    maxLines = 3,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = qualityNote,
                    onValueChange = { qualityNote = it },
                    label = { Text("Limitations / uncertainty note") },
                    maxLines = 2,
                    modifier = Modifier.fillMaxWidth()
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = unvalidated, onCheckedChange = { unvalidated = it })
                    Text("Mark source/estimate as unvalidated", style = MaterialTheme.typography.bodySmall)
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val numeric = valueText.trim().toDoubleOrNull()?.takeIf { it.isFinite() }
                    val textVal = if (numeric == null && valueText.isNotBlank()) valueText.trim() else null
                    onSave(
                        category,
                        sourceType,
                        sourceName.ifBlank { "Manual Entry" },
                        title.ifBlank { category.label },
                        numeric,
                        textVal,
                        unit,
                        notes.ifBlank { null },
                        qualityNote.ifBlank { null },
                        unvalidated
                    )
                },
                modifier = Modifier.testTag("record_save_button")
            ) {
                Text("Save")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        }
    )
}

private fun queryFileName(resolver: android.content.ContentResolver, uri: Uri): String? {
    return try {
        resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
            val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
            if (idx >= 0 && cursor.moveToFirst()) cursor.getString(idx) else null
        }
    } catch (_: Exception) {
        null
    }
}
