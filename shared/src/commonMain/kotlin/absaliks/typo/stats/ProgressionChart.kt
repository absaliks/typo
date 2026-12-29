package absaliks.typo.stats

import absaliks.typo.TypingTestEngine
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.roundToInt

enum class ChartMetric(val label: String) {
    CPM("CPM"),
    WPM("WPM"),
    ACCURACY("Accuracy"),
    CONSISTENCY("Consistency"),
}

private val PositiveGreen = Color(0xFF2E7D32)
private val NegativeRed = Color(0xFFD32F2F)

@Composable
fun ProgressionChartCard(
    sessions: List<SessionRecord>,
    modifier: Modifier = Modifier,
) {
    var selectedMetric by remember { mutableStateOf(ChartMetric.CPM) }

    val values = remember(sessions, selectedMetric) {
        sessions.map { session ->
            when (selectedMetric) {
                ChartMetric.CPM -> session.charsPerMinute.toDouble()
                ChartMetric.WPM -> session.wordsPerMinute
                ChartMetric.ACCURACY -> session.accuracyPercent
                ChartMetric.CONSISTENCY -> session.consistencyPercent
            }
        }
    }

    val rawCpmValues = remember(sessions, selectedMetric) {
        if (selectedMetric == ChartMetric.CPM) {
            sessions.map { it.rawCharsPerMinute.toDouble() }
        } else {
            emptyList()
        }
    }

    val movingAverage = remember(values, selectedMetric) {
        if ((selectedMetric == ChartMetric.CPM || selectedMetric == ChartMetric.WPM) && values.size >= 2) {
            values.indices.map { index ->
                val start = (index - 4).coerceAtLeast(0)
                values.subList(start, index + 1).average()
            }
        } else {
            emptyList()
        }
    }

    val primaryColor = MaterialTheme.colorScheme.primary
    val secondaryColor = MaterialTheme.colorScheme.tertiary
    val gridColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)
    val rawLineColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.65f)

    Card(
        modifier = modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
        ),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = "Progression Over Time",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                    )
                    if (values.size >= 4) {
                        val window = minOf(5, values.size / 2)
                        val earlyAvg = values.take(window).average()
                        val recentAvg = values.takeLast(window).average()
                        val delta = recentAvg - earlyAvg
                        val badgeColor = when {
                            delta > 0.05 -> PositiveGreen
                            delta < -0.05 -> NegativeRed
                            else -> MaterialTheme.colorScheme.onSurfaceVariant
                        }
                        val prefix = if (delta > 0.0) "+" else ""
                        val earlyText = formatMetricAxisValue(earlyAvg, selectedMetric)
                        val recentText = formatMetricAxisValue(recentAvg, selectedMetric)
                        val deltaText = when (selectedMetric) {
                            ChartMetric.CPM -> "$prefix${delta.roundToInt()} CPM"
                            ChartMetric.WPM -> "$prefix${TypingTestEngine.formatOneDecimal(delta)} WPM"
                            ChartMetric.ACCURACY, ChartMetric.CONSISTENCY ->
                                "$prefix${TypingTestEngine.formatOneDecimal(delta)}%"
                        }
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = "First $window avg $earlyText -> Latest $window avg $recentText",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Surface(
                                shape = RoundedCornerShape(6.dp),
                                color = badgeColor.copy(alpha = 0.14f),
                            ) {
                                Text(
                                    text = deltaText,
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = badgeColor,
                                )
                            }
                        }
                    } else {
                        Text(
                            text = "${sessions.size} session${if (sessions.size == 1) "" else "s"} in range",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ChartMetric.entries.forEach { metric ->
                        FilterChip(
                            selected = selectedMetric == metric,
                            onClick = { selectedMetric = metric },
                            label = { Text(metric.label) },
                        )
                    }
                }
            }

            if (sessions.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(160.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = "Complete a typing test to plot your progression.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                return@Column
            }

            Row(
                horizontalArrangement = Arrangement.spacedBy(16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                LegendItem(color = primaryColor, label = "Session ${selectedMetric.label}")
                if (movingAverage.isNotEmpty()) {
                    LegendItem(color = secondaryColor, label = "5-test avg")
                }
                if (rawCpmValues.isNotEmpty()) {
                    LegendItem(color = rawLineColor, label = "Raw CPM (dashed)")
                }
            }

            val allSeriesValues = buildList {
                addAll(values)
                addAll(movingAverage)
                addAll(rawCpmValues)
            }
            val [minY, maxY] = computeChartBounds(allSeriesValues, selectedMetric)
            val rangeY = (maxY - minY).coerceAtLeast(1.0)
            val tickValues = listOf(
                maxY,
                minY + rangeY * (2.0 / 3.0),
                minY + rangeY * (1.0 / 3.0),
                minY,
            )

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(200.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(
                    modifier = Modifier
                        .width(52.dp)
                        .fillMaxHeight(),
                    verticalArrangement = Arrangement.SpaceBetween,
                    horizontalAlignment = Alignment.End,
                ) {
                    tickValues.forEach { tick ->
                        Text(
                            text = formatMetricAxisValue(tick, selectedMetric),
                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.End,
                        )
                    }
                }

                Spacer(modifier = Modifier.width(10.dp))

                Canvas(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight(),
                ) {
                    val verticalPadding = 8.dp.toPx()
                    val horizontalPadding = 6.dp.toPx()
                    val chartWidth = (size.width - horizontalPadding * 2f).coerceAtLeast(1f)
                    val chartHeight = (size.height - verticalPadding * 2f).coerceAtLeast(1f)

                    fun yFor(value: Double): Float {
                        val normalized = ((value - minY) / rangeY).coerceIn(0.0, 1.0)
                        return verticalPadding + chartHeight * (1f - normalized.toFloat())
                    }

                    fun xFor(index: Int): Float {
                        return if (values.size == 1) {
                            size.width / 2f
                        } else {
                            horizontalPadding + chartWidth * (index.toFloat() / (values.size - 1).toFloat())
                        }
                    }

                    // 4 horizontal gridlines
                    for (step in 0..3) {
                        val y = verticalPadding + chartHeight * (step / 3f)
                        drawLine(
                            color = gridColor,
                            start = Offset(horizontalPadding, y),
                            end = Offset(size.width - horizontalPadding, y),
                            strokeWidth = 1.dp.toPx(),
                        )
                    }

                    // Raw CPM dashed overlay
                    if (rawCpmValues.size >= 2) {
                        val rawPath = Path().apply {
                            rawCpmValues.forEachIndexed { idx, value ->
                                val x = xFor(idx)
                                val y = yFor(value)
                                if (idx == 0) moveTo(x, y) else lineTo(x, y)
                            }
                        }
                        drawPath(
                            path = rawPath,
                            color = rawLineColor,
                            style = Stroke(
                                width = 1.5.dp.toPx(),
                                pathEffect = PathEffect.dashPathEffect(floatArrayOf(8f, 6f), 0f),
                                cap = StrokeCap.Round,
                                join = StrokeJoin.Round,
                            ),
                        )
                    }

                    // Translucent vertical fill beneath primary series
                    if (values.size >= 2) {
                        val fillPath = Path().apply {
                            val baselineY = verticalPadding + chartHeight
                            moveTo(xFor(0), baselineY)
                            values.forEachIndexed { idx, value ->
                                lineTo(xFor(idx), yFor(value))
                            }
                            lineTo(xFor(values.lastIndex), baselineY)
                            close()
                        }
                        drawPath(
                            path = fillPath,
                            brush = Brush.verticalGradient(
                                colors = listOf(
                                    primaryColor.copy(alpha = 0.24f),
                                    primaryColor.copy(alpha = 0.02f),
                                ),
                                startY = verticalPadding,
                                endY = verticalPadding + chartHeight,
                            ),
                        )

                        val linePath = Path().apply {
                            values.forEachIndexed { idx, value ->
                                val x = xFor(idx)
                                val y = yFor(value)
                                if (idx == 0) moveTo(x, y) else lineTo(x, y)
                            }
                        }
                        drawPath(
                            path = linePath,
                            color = primaryColor,
                            style = Stroke(
                                width = 2.5.dp.toPx(),
                                cap = StrokeCap.Round,
                                join = StrokeJoin.Round,
                            ),
                        )
                    }

                    // 5-test moving average
                    if (movingAverage.size >= 2) {
                        val avgPath = Path().apply {
                            movingAverage.forEachIndexed { idx, value ->
                                val x = xFor(idx)
                                val y = yFor(value)
                                if (idx == 0) moveTo(x, y) else lineTo(x, y)
                            }
                        }
                        drawPath(
                            path = avgPath,
                            color = secondaryColor,
                            style = Stroke(
                                width = 2.dp.toPx(),
                                cap = StrokeCap.Round,
                                join = StrokeJoin.Round,
                            ),
                        )
                    }

                    // Data points
                    val pointRadius = if (values.size <= 35) 3.5.dp.toPx() else 2.dp.toPx()
                    values.forEachIndexed { idx, value ->
                        val center = Offset(xFor(idx), yFor(value))
                        drawCircle(
                            color = primaryColor,
                            radius = pointRadius,
                            center = center,
                        )
                    }
                }
            }

            // Bottom X-axis labels
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 62.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                if (sessions.size == 1) {
                    Spacer(modifier = Modifier.weight(1f))
                    Text(
                        text = formatShortDate(sessions.first().completedAtEpochMs),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(modifier = Modifier.weight(1f))
                } else {
                    Text(
                        text = formatShortDate(sessions.first().completedAtEpochMs),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (sessions.size >= 3) {
                        Text(
                            text = formatShortDate(sessions[sessions.size / 2].completedAtEpochMs),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Text(
                        text = formatShortDate(sessions.last().completedAtEpochMs),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

@Composable
private fun LegendItem(
    color: Color,
    label: String,
) {
    Row(
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(8.dp)
                .clip(CircleShape)
                .background(color),
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

private fun computeChartBounds(values: List<Double>, metric: ChartMetric): Pair<Double, Double> {
    if (values.isEmpty()) return 0.0 to 100.0
    val rawMin = values.minOrNull() ?: 0.0
    val rawMax = values.maxOrNull() ?: 0.0

    return when (metric) {
        ChartMetric.ACCURACY, ChartMetric.CONSISTENCY -> {
            val minBound = (floor(rawMin / 10.0) * 10.0 - 5.0).coerceAtLeast(0.0)
            val maxBound = (ceil(rawMax / 5.0) * 5.0 + 2.0).coerceAtMost(100.0)
            if (maxBound - minBound < 10.0) {
                (maxBound - 10.0).coerceAtLeast(0.0) to 100.0
            } else {
                minBound to maxBound
            }
        }

        ChartMetric.CPM, ChartMetric.WPM -> {
            if (rawMin == rawMax) {
                val pad = if (metric == ChartMetric.CPM) 10.0 else 4.0
                (rawMin - pad).coerceAtLeast(0.0) to (rawMax + pad)
            } else {
                val pad = (rawMax - rawMin) * 0.12
                (floor((rawMin - pad).coerceAtLeast(0.0))) to ceil(rawMax + pad)
            }
        }
    }
}

private fun formatMetricAxisValue(value: Double, metric: ChartMetric): String = when (metric) {
    ChartMetric.CPM -> value.roundToInt().toString()
    ChartMetric.WPM -> TypingTestEngine.formatOneDecimal(value)
    ChartMetric.ACCURACY, ChartMetric.CONSISTENCY -> "${value.roundToInt()}%"
}
