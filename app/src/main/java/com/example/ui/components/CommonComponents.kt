package com.example.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.SourceType
import com.example.ui.theme.HealthCoachColors
import java.util.Locale

@Composable
fun ProvenanceBadge(
    sourceType: SourceType,
    unvalidated: Boolean = false,
    modifier: Modifier = Modifier
) {
    val sem = HealthCoachColors.semantic
    val (bg, fg) = when (sourceType) {
        SourceType.RAW_SIGNAL -> sem.rawSignalBg to sem.rawSignalFg
        SourceType.DEVICE_PROCESSED_ESTIMATE -> sem.deviceEstimateBg to sem.deviceEstimateFg
        SourceType.USER_OBSERVATION -> sem.userObservationBg to sem.userObservationFg
        SourceType.CLINICAL_RECORD -> sem.clinicalRecordBg to sem.clinicalRecordFg
    }
    Row(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Surface(
            color = bg,
            shape = RoundedCornerShape(50.dp)
        ) {
            Text(
                text = sourceType.shortLabel,
                style = MaterialTheme.typography.labelSmall,
                color = fg,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.padding(horizontal = 9.dp, vertical = 3.dp),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        if (unvalidated) {
            Surface(
                color = sem.cautionBg,
                shape = RoundedCornerShape(50.dp)
            ) {
                Text(
                    text = "Unvalidated",
                    style = MaterialTheme.typography.labelSmall,
                    color = sem.cautionFg,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                    maxLines = 1
                )
            }
        }
    }
}

@Composable
fun CautionBanner(
    title: String,
    body: String,
    icon: ImageVector = Icons.Outlined.Shield,
    modifier: Modifier = Modifier
) {
    val sem = HealthCoachColors.semantic
    Surface(
        modifier = modifier.fillMaxWidth(),
        color = sem.cautionBg,
        shape = MaterialTheme.shapes.medium
    ) {
        Row(
            modifier = Modifier.padding(14.dp),
            verticalAlignment = Alignment.Top
        ) {
            Icon(
                imageVector = icon,
                contentDescription = title,
                tint = sem.cautionFg,
                modifier = Modifier
                    .padding(top = 2.dp)
                    .size(20.dp)
            )
            Spacer(Modifier.width(12.dp))
            Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    color = sem.cautionFg
                )
                Text(
                    text = body,
                    style = MaterialTheme.typography.bodySmall,
                    color = sem.cautionFg
                )
            }
        }
    }
}

@Composable
fun SectionHeader(
    title: String,
    subtitle: String? = null,
    modifier: Modifier = Modifier,
    trailing: (@Composable () -> Unit)? = null
) {
    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onSurface
            )
            if (!subtitle.isNullOrBlank()) {
                Spacer(Modifier.height(2.dp))
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        if (trailing != null) {
            Spacer(Modifier.width(8.dp))
            trailing()
        }
    }
}

@Composable
fun EmptyStateCard(
    icon: ImageVector = Icons.Outlined.Info,
    title: String,
    body: String,
    modifier: Modifier = Modifier,
    action: (@Composable () -> Unit)? = null
) {
    Card(
        modifier = modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow
        )
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(22.dp),
            horizontalAlignment = Alignment.Start,
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(44.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.primaryContainer),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = title,
                    tint = MaterialTheme.colorScheme.onPrimaryContainer,
                    modifier = Modifier.size(22.dp)
                )
            }
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = body,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            if (action != null) {
                Spacer(Modifier.height(4.dp))
                action()
            }
        }
    }
}

@Composable
fun MetricTrendCanvas(
    points: List<Pair<Long, Double>>,
    lineColor: Color,
    unit: String,
    modifier: Modifier = Modifier
) {
    val gridColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)
    val sorted = points.sortedBy { it.first }
    if (sorted.isEmpty()) return

    val minVal = sorted.minOf { it.second }
    val maxVal = sorted.maxOf { it.second }
    val span = (maxVal - minVal).takeIf { it > 0.0001 } ?: 1.0

    Column(modifier = modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = String.format(Locale.US, "Max %.1f %s", maxVal, unit).trim(),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(
                text = "${sorted.size} point(s)",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Spacer(Modifier.height(6.dp))
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(170.dp)
                .clip(MaterialTheme.shapes.medium)
                .background(MaterialTheme.colorScheme.surfaceContainerLowest)
                .padding(14.dp)
        ) {
            val w = size.width
            val h = size.height
            // Horizontal guide lines
            for (step in 0..2) {
                val y = h * (step / 2f)
                drawLine(
                    color = gridColor,
                    start = Offset(0f, y),
                    end = Offset(w, y),
                    strokeWidth = 1.5f
                )
            }

            if (sorted.size == 1) {
                val cx = w / 2f
                val cy = h / 2f
                drawCircle(color = lineColor, radius = 9f, center = Offset(cx, cy))
                return@Canvas
            }

            val minT = sorted.first().first.toDouble()
            val tSpan = (sorted.last().first - sorted.first().first).toDouble().takeIf { it > 0 } ?: 1.0

            val path = Path()
            sorted.forEachIndexed { idx, (t, v) ->
                val x = ((t.toDouble() - minT) / tSpan * w).toFloat()
                val normalized = ((v - minVal) / span).toFloat()
                val y = h - (normalized * h)
                if (idx == 0) path.moveTo(x, y) else path.lineTo(x, y)
            }
            drawPath(
                path = path,
                color = lineColor,
                style = Stroke(width = 5f, cap = StrokeCap.Round, join = StrokeJoin.Round)
            )
            sorted.forEach { (t, v) ->
                val x = ((t.toDouble() - minT) / tSpan * w).toFloat()
                val normalized = ((v - minVal) / span).toFloat()
                val y = h - (normalized * h)
                drawCircle(color = lineColor, radius = 7f, center = Offset(x, y))
            }
        }
        Spacer(Modifier.height(6.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = String.format(Locale.US, "Min %.1f %s", minVal, unit).trim(),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(
                text = "Correlation ≠ causation",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}
