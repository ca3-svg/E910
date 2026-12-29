package com.example.ui.screens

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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoGraph
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.data.HealthCategory
import com.example.data.HealthRecord
import com.example.data.SourceType
import com.example.ui.DataUiState
import com.example.ui.components.CautionBanner
import com.example.ui.components.EmptyStateCard
import com.example.ui.components.MetricTrendCanvas
import com.example.ui.components.SectionHeader
import java.util.Locale

@Composable
fun TrendsScreen(
    recordsState: DataUiState<List<HealthRecord>>,
    modifier: Modifier = Modifier
) {
    val numericCategories = remember {
        listOf(
            HealthCategory.GLUCOSE,
            HealthCategory.WEIGHT,
            HealthCategory.ENERGY,
            HealthCategory.MOOD,
            HealthCategory.PAIN,
            HealthCategory.INFLAMMATION,
            HealthCategory.SLEEP,
            HealthCategory.ACTIVITY
        )
    }
    var selectedCategory by remember { mutableStateOf(HealthCategory.ENERGY) }
    var selectedSource by remember { mutableStateOf<SourceType?>(null) }

    val allRecords = (recordsState as? DataUiState.Success)?.data.orEmpty()
    val categoryRecords = remember(allRecords, selectedCategory, selectedSource) {
        allRecords.filter {
            it.categoryEnum == selectedCategory &&
                (selectedSource == null || it.sourceTypeEnum == selectedSource)
        }
    }
    val numericRecords = remember(categoryRecords) {
        categoryRecords.filter { it.numericValue?.isFinite() == true }
    }
    val unitGroups = remember(numericRecords, selectedCategory) {
        numericRecords.groupBy { it.unit.trim().ifEmpty { selectedCategory.defaultUnit } }
    }
    val unitLabel = remember(unitGroups, selectedCategory) {
        unitGroups.maxByOrNull { it.value.size }?.key ?: selectedCategory.defaultUnit
    }
    val mixedUnitExcludedCount = remember(unitGroups, unitLabel) {
        if (unitGroups.size <= 1) 0
        else unitGroups.filterKeys { it != unitLabel }.values.sumOf { it.size }
    }
    val matchingUnitRecords = remember(unitGroups, unitLabel) {
        unitGroups[unitLabel].orEmpty()
    }
    val numericPoints = remember(matchingUnitRecords) {
        matchingUnitRecords.mapNotNull { r ->
            r.numericValue?.takeIf { it.isFinite() }?.let { v -> r.recordedAtEpochMs to v }
        }
    }
    val unvalidatedCount = remember(matchingUnitRecords) { matchingUnitRecords.count { it.unvalidated } }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            SectionHeader(
                title = "Trends & Review",
                subtitle = "Explore logged changes without assuming causation"
            )
        }

        item {
            CautionBanner(
                title = "Pattern Review Guardrail",
                body = "Trends reflect your recorded entries only. Correlation does not establish causation. Unverified E910 band metrics are excluded.",
                icon = Icons.Outlined.Info
            )
        }

        item {
            Text(
                text = "Metric",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(6.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                numericCategories.forEach { cat ->
                    FilterChip(
                        selected = selectedCategory == cat,
                        onClick = { selectedCategory = cat },
                        label = { Text(cat.label.removePrefix("Perceived ")) },
                        modifier = Modifier.testTag("trend_cat_${cat.name.lowercase(Locale.ROOT)}")
                    )
                }
            }
        }

        item {
            Text(
                text = "Filter by provenance",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(6.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                FilterChip(
                    selected = selectedSource == null,
                    onClick = { selectedSource = null },
                    label = { Text("All sources") }
                )
                SourceType.entries.forEach { src ->
                    FilterChip(
                        selected = selectedSource == src,
                        onClick = { selectedSource = if (selectedSource == src) null else src },
                        label = { Text(src.shortLabel) }
                    )
                }
            }
        }

        item {
            if (numericPoints.isEmpty()) {
                EmptyStateCard(
                    icon = Icons.Outlined.AutoGraph,
                    title = "No numeric ${selectedCategory.label.lowercase(Locale.ROOT)} points yet",
                    body = "Log entries in Today or Journal (or import a Dexcom G7 CSV for glucose) to inspect real trends over time."
                )
            } else {
                Card(
                    shape = MaterialTheme.shapes.large,
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surfaceContainerLow
                    )
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        val avg = numericPoints.map { it.second }.average()
                        val min = numericPoints.minOf { it.second }
                        val max = numericPoints.maxOf { it.second }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            StatPill("Average", String.format(Locale.US, "%.1f %s", avg, unitLabel).trim(), Modifier.weight(1f))
                            StatPill("Range", String.format(Locale.US, "%.1f–%.1f", min, max), Modifier.weight(1f))
                            StatPill("Samples", "${numericPoints.size}", Modifier.weight(1f))
                        }

                        MetricTrendCanvas(
                            points = numericPoints,
                            lineColor = when (selectedCategory) {
                                HealthCategory.GLUCOSE -> MaterialTheme.colorScheme.tertiary
                                HealthCategory.PAIN, HealthCategory.INFLAMMATION -> MaterialTheme.colorScheme.secondary
                                else -> MaterialTheme.colorScheme.primary
                            },
                            unit = unitLabel
                        )

                        if (mixedUnitExcludedCount > 0) {
                            Text(
                                text = "Mixed units detected. Showing $unitLabel only; excluded $mixedUnitExcludedCount record(s) in other unit(s) so averages stay accurate.",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.secondary
                            )
                        }

                        if (unvalidatedCount > 0) {
                            Text(
                                text = "Includes $unvalidatedCount entry/entries flagged as unvalidated.",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.secondary
                            )
                        }
                    }
                }
            }
        }

        // Source Coverage Breakdown
        item {
            SectionHeader(
                title = "Provenance Coverage",
                subtitle = "Distribution of all stored records by evidence type"
            )
        }
        item {
            Card(
                shape = MaterialTheme.shapes.large,
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.surfaceContainerLowest
                )
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    SourceType.entries.forEach { src ->
                        val count = allRecords.count { it.sourceTypeEnum == src }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(src.label, style = MaterialTheme.typography.titleSmall)
                                Text(
                                    src.description,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Text(
                                text = "$count",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.padding(start = 12.dp)
                            )
                        }
                    }
                }
            }
        }

        item { Spacer(Modifier.height(12.dp)) }
    }
}

@Composable
private fun StatPill(
    label: String,
    value: String,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier,
        color = MaterialTheme.colorScheme.surfaceContainerLowest,
        shape = MaterialTheme.shapes.medium
    ) {
        Column(modifier = Modifier.padding(10.dp)) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(
                text = value,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface
            )
        }
    }
}
