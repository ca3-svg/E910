package com.example.ui.screens

import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.EditNote
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material.icons.outlined.UploadFile
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.example.R
import com.example.data.DueDiligenceState
import com.example.data.DueDiligenceStatus
import com.example.data.E910ReferenceData
import com.example.data.HealthCategory
import com.example.data.HealthRecord
import com.example.data.HealthRepository
import com.example.data.SourceType
import com.example.ui.DataUiState
import com.example.ui.components.EmptyStateCard
import com.example.ui.components.ProvenanceBadge
import com.example.ui.components.SectionHeader
import java.util.Locale

@Composable
fun TodayScreen(
    userEmail: String?,
    recordsState: DataUiState<List<HealthRecord>>,
    dueDiligenceState: DataUiState<List<DueDiligenceState>>,
    onQuickAddRecord: (
        category: HealthCategory,
        sourceType: SourceType,
        sourceName: String,
        title: String,
        numericValue: Double?,
        unit: String,
        notes: String?
    ) -> Unit,
    onOpenJournal: () -> Unit,
    onOpenDevices: () -> Unit,
    onOpenCoach: () -> Unit,
    modifier: Modifier = Modifier
) {
    var showCheckInDialog by remember { mutableStateOf(false) }

    val records = (recordsState as? DataUiState.Success)?.data.orEmpty()
    val ddItems = (dueDiligenceState as? DataUiState.Success)?.data.orEmpty()
    val verifiedCount = ddItems.count { it.statusEnum == DueDiligenceStatus.VERIFIED }
    val totalChecklist = E910ReferenceData.checklistQuestions.size

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        item {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(152.dp)
                    .clip(MaterialTheme.shapes.extraLarge)
            ) {
                AsyncImage(
                    model = R.drawable.hero_wellness_banner,
                    contentDescription = "Morning botanical wellness banner",
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
                Column(
                    modifier = Modifier
                        .align(Alignment.CenterStart)
                        .padding(horizontal = 20.dp, vertical = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(
                        text = if (!userEmail.isNullOrBlank()) userEmail.substringBefore("@").replaceFirstChar { it.uppercase() } else "Welcome",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary
                    )
                    Text(
                        text = "Your daily health\ncontext, grounded",
                        style = MaterialTheme.typography.headlineLarge,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = "No diagnosis • Provenance tracked",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        // E910 Safety Gate Card
        item {
            Surface(
                shape = MaterialTheme.shapes.large,
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(onClick = onOpenDevices)
                    .testTag("today_e910_status_card")
            ) {
                Row(
                    modifier = Modifier.padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Shield,
                        contentDescription = "E910 status",
                        tint = MaterialTheme.colorScheme.secondary,
                        modifier = Modifier.size(26.dp)
                    )
                    Spacer(Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = stringResource(R.string.e910_status_title),
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = "$verifiedCount / $totalChecklist supplier checks verified — tap to review.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }

        // Quick Actions
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Button(
                    onClick = { showCheckInDialog = true },
                    modifier = Modifier
                        .weight(1f)
                        .height(50.dp)
                        .testTag("quick_checkin_button"),
                    shape = MaterialTheme.shapes.medium
                ) {
                    Icon(Icons.Outlined.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Check-in", maxLines = 1)
                }
                FilledTonalButton(
                    onClick = onOpenJournal,
                    modifier = Modifier
                        .weight(1f)
                        .height(50.dp)
                        .testTag("today_import_button"),
                    shape = MaterialTheme.shapes.medium
                ) {
                    Icon(Icons.Outlined.UploadFile, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Import CSV", maxLines = 1)
                }
            }
        }

        // Tracked Indicators Snapshot (honest empty "—" values when unlogged)
        item {
            SectionHeader(
                title = "Latest Indicators",
                subtitle = "Exact values with source types — blank means not yet logged"
            )
        }

        item {
            val latestByCategory = remember(records) {
                records.groupBy { it.categoryEnum }
                    .mapValues { (_, list) -> list.maxByOrNull { it.recordedAtEpochMs } }
            }
            val featured = listOf(
                HealthCategory.ENERGY,
                HealthCategory.MOOD,
                HealthCategory.PAIN,
                HealthCategory.INFLAMMATION,
                HealthCategory.WEIGHT,
                HealthCategory.GLUCOSE
            )
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                featured.chunked(2).forEach { pair ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        pair.forEach { cat ->
                            IndicatorTile(
                                category = cat,
                                record = latestByCategory[cat],
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                }
            }
        }

        // Recent Entries
        item {
            SectionHeader(
                title = "Recent Entries",
                subtitle = "${records.size} cloud record(s)",
                trailing = {
                    if (records.isNotEmpty()) {
                        TextButton(onClick = onOpenJournal) {
                            Text("View all")
                        }
                    }
                }
            )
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
                EmptyStateCard(
                    title = "Could not load records",
                    body = recordsState.message
                )
            }

            is DataUiState.Success -> {
                if (recordsState.data.isEmpty()) {
                    item {
                        EmptyStateCard(
                            icon = Icons.Outlined.EditNote,
                            title = "No health records logged yet",
                            body = "Start with a quick self check-in or import a Dexcom G7 Clarity CSV file from the Journal tab. All records remain strictly private to your account.",
                            action = {
                                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                    OutlinedButton(onClick = { showCheckInDialog = true }) {
                                        Text("Log first check-in")
                                    }
                                    TextButton(onClick = onOpenCoach) {
                                        Text("Ask Coach")
                                    }
                                }
                            }
                        )
                    }
                } else {
                    items(recordsState.data.take(5), key = { it.id }) { rec ->
                        RecentRecordRow(record = rec)
                    }
                }
            }
        }

        item { Spacer(Modifier.height(12.dp)) }
    }

    if (showCheckInDialog) {
        QuickCheckInDialog(
            onDismiss = { showCheckInDialog = false },
            onSave = { category, score, note ->
                onQuickAddRecord(
                    category,
                    SourceType.USER_OBSERVATION,
                    "Manual Check-in",
                    "${category.label} check-in",
                    score.toDouble(),
                    "/10",
                    note.ifBlank { null }
                )
                showCheckInDialog = false
            }
        )
    }
}

@Composable
private fun IndicatorTile(
    category: HealthCategory,
    record: HealthRecord?,
    modifier: Modifier = Modifier
) {
    Card(
        modifier = modifier,
        shape = MaterialTheme.shapes.large,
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
            Text(
                text = category.label,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            val displayVal = when {
                record == null -> "—"
                record.numericValue != null -> {
                    val v = record.numericValue
                    val fmt = if (!v.isFinite()) {
                        "—"
                    } else if (v % 1.0 == 0.0 && kotlin.math.abs(v) < 1e15) {
                        v.toLong().toString()
                    } else {
                        String.format(Locale.US, "%.1f", v)
                    }
                    "$fmt ${record.unit}".trim()
                }
                !record.textValue.isNullOrBlank() -> record.textValue
                else -> "Logged"
            }
            Text(
                text = displayVal,
                style = MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.SemiBold,
                color = if (record == null) MaterialTheme.colorScheme.outline else MaterialTheme.colorScheme.onSurface
            )
            if (record != null) {
                ProvenanceBadge(
                    sourceType = record.sourceTypeEnum,
                    unvalidated = record.unvalidated
                )
                Text(
                    text = HealthRepository.formatEpoch(record.recordedAtEpochMs),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            } else {
                Text(
                    text = "Not logged",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.outline
                )
            }
        }
    }
}

@Composable
private fun RecentRecordRow(record: HealthRecord) {
    Card(
        shape = MaterialTheme.shapes.medium,
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow
        )
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Text(
                    text = record.title.ifBlank { record.categoryEnum.label },
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface
                )
                ProvenanceBadge(
                    sourceType = record.sourceTypeEnum,
                    unvalidated = record.unvalidated
                )
                Text(
                    text = "${record.sourceName} • ${HealthRepository.formatEpoch(record.recordedAtEpochMs)} (${record.timezoneOffset})",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                if (!record.notes.isNullOrBlank()) {
                    Text(
                        text = record.notes,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            val rightVal = when {
                record.numericValue != null -> {
                    val v = record.numericValue
                    val num = if (!v.isFinite()) {
                        "—"
                    } else if (v % 1.0 == 0.0 && kotlin.math.abs(v) < 1e15) {
                        v.toLong().toString()
                    } else {
                        String.format(Locale.US, "%.1f", v)
                    }
                    "$num ${record.unit}".trim()
                }
                !record.textValue.isNullOrBlank() -> record.textValue
                else -> ""
            }
            if (rightVal.isNotEmpty()) {
                Spacer(Modifier.width(10.dp))
                Surface(
                    color = MaterialTheme.colorScheme.primaryContainer,
                    shape = RoundedCornerShape(10.dp)
                ) {
                    Text(
                        text = rightVal,
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun QuickCheckInDialog(
    onDismiss: () -> Unit,
    onSave: (HealthCategory, Int, String) -> Unit
) {
    val options = listOf(
        HealthCategory.ENERGY,
        HealthCategory.MOOD,
        HealthCategory.PAIN,
        HealthCategory.INFLAMMATION
    )
    var selected by remember { mutableStateOf(HealthCategory.ENERGY) }
    var score by remember { mutableFloatStateOf(5f) }
    var note by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(Icons.Outlined.CheckCircle, contentDescription = null) },
        title = { Text("Quick Self Check-in") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    text = "Logged strictly as a subjective User Observation with your current timezone.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    options.chunked(2).forEach { pair ->
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            pair.forEach { cat ->
                                val active = cat == selected
                                Surface(
                                    onClick = { selected = cat },
                                    color = if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainerHigh,
                                    shape = RoundedCornerShape(50.dp),
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Text(
                                        text = cat.label.removePrefix("Perceived "),
                                        style = MaterialTheme.typography.labelMedium,
                                        color = if (active) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 10.dp),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }
                    }
                }
                Text(
                    text = "Rating: ${score.toInt()} / 10",
                    style = MaterialTheme.typography.titleSmall
                )
                Slider(
                    value = score,
                    onValueChange = { score = it },
                    valueRange = 1f..10f,
                    steps = 8,
                    modifier = Modifier.testTag("checkin_score_slider")
                )
                OutlinedTextField(
                    value = note,
                    onValueChange = { note = it },
                    label = { Text("Context (sleep, meal, activity, flare)") },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("checkin_note_input"),
                    maxLines = 3
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { onSave(selected, score.toInt(), note) },
                modifier = Modifier.testTag("checkin_save_button")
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
