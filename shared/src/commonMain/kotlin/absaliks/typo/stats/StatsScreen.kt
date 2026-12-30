package absaliks.typo.stats

import absaliks.typo.TypingTestEngine
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

private enum class KeyInsightTab(val label: String) {
    MOST_MISTYPED("Most Mistyped"),
    SLOWEST_KEYS("Slowest Keys"),
}

private val PositiveTint = Color(0xFF2E7D32)
private val ErrorTint = Color(0xFFD32F2F)

@Composable
fun StatsScreen(
    snapshot: StatsSnapshot?,
    isLoading: Boolean,
    errorMessage: String?,
    selectedRange: StatsRange,
    wordFilter: WordRankingFilter,
    onSelectRange: (StatsRange) -> Unit,
    onUpdateWordFilter: (WordRankingFilter) -> Unit,
    onClearStats: () -> Unit,
    onStartTyping: () -> Unit,
    modifier: Modifier = Modifier,
    databasePath: String? = null,
) {
    var showClearDialog by remember { mutableStateOf(false) }
    var selectedKeyTab by remember { mutableStateOf(KeyInsightTab.MOST_MISTYPED) }
    val scrollState = rememberScrollState()
    val resolvedDatabasePath = snapshot?.databaseInfo?.path ?: databasePath
    val databaseSizeBytes = snapshot?.databaseInfo?.sizeBytes

    if (showClearDialog) {
        AlertDialog(
            onDismissRequest = { showClearDialog = false },
            title = { Text("Clear all statistics?") },
            text = {
                Text("This permanently deletes all saved typing sessions, word speeds, and key performance records.")
            },
            confirmButton = {
                Button(
                    onClick = {
                        showClearDialog = false
                        onClearStats()
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = ErrorTint),
                ) {
                    Text("Clear Stats")
                }
            },
            dismissButton = {
                TextButton(onClick = { showClearDialog = false }) {
                    Text("Cancel")
                }
            },
        )
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(scrollState),
        contentAlignment = Alignment.TopCenter,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 940.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(20.dp),
        ) {
            // Header & Controls
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                val clearStatsEnabled = (snapshot?.allTimeSessionCount ?: 0) > 0
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalAlignment = Alignment.Bottom,
                    ) {
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            Text(
                                text = "Statistics & Progression",
                                style = MaterialTheme.typography.headlineMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onBackground,
                            )
                            val totalCount = snapshot?.allTimeSessionCount ?: 0
                            Text(
                                text = "$totalCount total test${if (totalCount == 1) "" else "s"} saved",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }

                        if (resolvedDatabasePath == null) {
                            ClearStatsButton(
                                enabled = clearStatsEnabled,
                                onClick = { showClearDialog = true },
                            )
                        }
                    }

                    if (resolvedDatabasePath != null) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Box(
                                modifier = Modifier.weight(1f),
                                contentAlignment = Alignment.CenterStart,
                            ) {
                                DatabaseInfoBar(
                                    path = resolvedDatabasePath,
                                    sizeBytes = databaseSizeBytes,
                                )
                            }

                            ClearStatsButton(
                                enabled = clearStatsEnabled,
                                onClick = { showClearDialog = true },
                            )
                        }
                    }
                }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    StatsRange.entries.forEach { range ->
                        FilterChip(
                            selected = selectedRange == range,
                            onClick = { onSelectRange(range) },
                            label = { Text(range.label) },
                        )
                    }
                }
            }

            if (errorMessage != null) {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(10.dp),
                    color = ErrorTint.copy(alpha = 0.1f),
                ) {
                    Text(
                        text = errorMessage,
                        modifier = Modifier.padding(14.dp),
                        style = MaterialTheme.typography.bodyMedium,
                        color = ErrorTint,
                    )
                }
            }

            when {
                isLoading && snapshot == null -> {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 64.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            CircularProgressIndicator()
                            Text(
                                text = "Loading statistics...",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }

                snapshot == null || snapshot.summary.sessionCount == 0 -> {
                    val hasAnyHistory = (snapshot?.allTimeSessionCount ?: 0) > 0
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                        ),
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 48.dp, horizontal = 24.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Text(
                                text = if (hasAnyHistory) {
                                    "No tests in ${selectedRange.label}"
                                } else {
                                    "No typing stats yet"
                                },
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold,
                            )
                            Text(
                                text = if (hasAnyHistory) {
                                    "Switch to All time or complete a new test to see statistics here."
                                } else {
                                    "Complete your first typing test to start tracking speed progression, fastest and slowest words, and weak keys."
                                },
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                textAlign = TextAlign.Center,
                            )
                            Spacer(modifier = Modifier.height(4.dp))
                            if (hasAnyHistory) {
                                Button(onClick = { onSelectRange(StatsRange.ALL_TIME) }) {
                                    Text("Show All Time")
                                }
                            } else {
                                Button(onClick = onStartTyping) {
                                    Text("Start Typing Test")
                                }
                            }
                        }
                    }
                }

                else -> {
                    val summary = snapshot.summary
                    val avgElapsedMs = if (summary.sessionCount == 0) {
                        0L
                    } else {
                        summary.totalElapsedMillis / summary.sessionCount
                    }

                    // Overview KPI grid: 2 rows x 4 balanced cards
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            KpiCard(
                                modifier = Modifier.weight(1f),
                                label = "Avg Speed",
                                value = "${summary.averageCpm.roundToInt()} CPM",
                                subtitle = "${TypingTestEngine.formatOneDecimal(summary.averageWpm)} WPM",
                                deltaText = summary.recentCpmDelta?.let {
                                    val prefix = if (it > 0.0) "+" else ""
                                    "$prefix${it.roundToInt()}"
                                },
                                deltaValue = summary.recentCpmDelta,
                            )
                            KpiCard(
                                modifier = Modifier.weight(1f),
                                label = "Personal Best",
                                value = "${summary.bestCpm} CPM",
                                subtitle = "${TypingTestEngine.formatOneDecimal(summary.bestWpm)} WPM \u2022 Burst ${summary.bestBurstCpm}",
                            )
                            KpiCard(
                                modifier = Modifier.weight(1f),
                                label = "Accuracy",
                                value = TypingTestEngine.formatAccuracy(summary.averageAccuracyPercent),
                                subtitle = "${TypingTestEngine.formatCount(summary.totalTypos)} typos",
                                deltaText = summary.recentAccuracyDelta?.let {
                                    val prefix = if (it > 0.0) "+" else ""
                                    "$prefix${TypingTestEngine.formatOneDecimal(it)}%"
                                },
                                deltaValue = summary.recentAccuracyDelta,
                            )
                            KpiCard(
                                modifier = Modifier.weight(1f),
                                label = "Consistency",
                                value = TypingTestEngine.formatAccuracy(summary.averageConsistencyPercent),
                                subtitle = "Avg key ${summary.averageInterKeyMillis.roundToInt()} ms",
                            )
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            KpiCard(
                                modifier = Modifier.weight(1f),
                                label = "Raw Speed",
                                value = "${summary.averageRawCpm.roundToInt()} CPM",
                                subtitle = "${TypingTestEngine.formatCount(summary.totalBackspaces)} backspaces",
                            )
                            KpiCard(
                                modifier = Modifier.weight(1f),
                                label = "Volume",
                                value = "${summary.sessionCount} tests",
                                subtitle = "${TypingTestEngine.formatCount(summary.totalCharsTyped)} chars \u2022 ${TypingTestEngine.formatCount(summary.totalWordsTyped)} words",
                            )
                            KpiCard(
                                modifier = Modifier.weight(1f),
                                label = "Practice Time",
                                value = TypingTestEngine.formatTotalPracticeTime(summary.totalElapsedMillis),
                                subtitle = "Avg ${TypingTestEngine.formatDurationSeconds(avgElapsedMs)} / test",
                            )
                            KpiCard(
                                modifier = Modifier.weight(1f),
                                label = "Streak",
                                value = "${summary.currentStreakDays}d",
                                subtitle = "Best ${summary.longestStreakDays}d",
                            )
                        }
                    }

                    // Progression chart
                    ProgressionChartCard(sessions = snapshot.sessionsChronological)

                    // Fastest & Slowest Words
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = "Fastest & Slowest Words",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold,
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                FilterChip(
                                    selected = wordFilter.minWordLength >= 3,
                                    onClick = {
                                        onUpdateWordFilter(
                                            wordFilter.copy(
                                                minWordLength = if (wordFilter.minWordLength >= 3) 1 else 3,
                                            ),
                                        )
                                    },
                                    label = { Text("3+ chars") },
                                )
                                FilterChip(
                                    selected = wordFilter.minOccurrences >= 2,
                                    onClick = {
                                        onUpdateWordFilter(
                                            wordFilter.copy(
                                                minOccurrences = if (wordFilter.minOccurrences >= 2) 1 else 2,
                                            ),
                                        )
                                    },
                                    label = { Text("Repeated (2+)") },
                                )
                            }
                        }

                        val maxWordCpm = (
                            snapshot.fastestWords.maxOfOrNull { it.averageCpm }
                                ?: snapshot.slowestWords.maxOfOrNull { it.averageCpm }
                                ?: 1
                            ).coerceAtLeast(1)

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(16.dp),
                        ) {
                            WordRankingCard(
                                modifier = Modifier.weight(1f),
                                title = "Fastest Words",
                                words = snapshot.fastestWords,
                                maxCpm = maxWordCpm,
                                barColor = PositiveTint,
                            )
                            WordRankingCard(
                                modifier = Modifier.weight(1f),
                                title = "Slowest Words",
                                words = snapshot.slowestWords,
                                maxCpm = maxWordCpm,
                                barColor = MaterialTheme.colorScheme.secondary,
                            )
                        }
                    }

                    // Key Performance card
                    KeyPerformanceCard(
                        selectedTab = selectedKeyTab,
                        onSelectTab = { selectedKeyTab = it },
                        mostMistyped = snapshot.mostMistypedChars,
                        slowest = snapshot.slowestChars,
                    )

                    // Recent Sessions History card
                    RecentSessionsCard(
                        recentSessions = snapshot.recentSessions,
                        totalInRange = summary.sessionCount,
                    )
                }
            }
        }
    }
}

@Composable
private fun ClearStatsButton(
    enabled: Boolean,
    onClick: () -> Unit,
) {
    TextButton(
        onClick = onClick,
        enabled = enabled,
        colors = ButtonDefaults.textButtonColors(contentColor = ErrorTint),
    ) {
        Text("Clear Stats")
    }
}

@Composable
private fun DatabaseInfoBar(
    path: String,
    sizeBytes: Long?,
) {
    val clipboard = LocalClipboard.current
    val coroutineScope = rememberCoroutineScope()
    var copyFeedbackCount by remember(path) { mutableStateOf(0) }
    var showCopiedFeedback by remember(path) { mutableStateOf(false) }

    LaunchedEffect(path, copyFeedbackCount) {
        if (copyFeedbackCount == 0) return@LaunchedEffect
        showCopiedFeedback = true
        delay(2_000L)
        showCopiedFeedback = false
    }

    Surface(
        shape = RoundedCornerShape(8.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = "Database:",
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.Medium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                softWrap = false,
            )
            Text(
                text = path,
                modifier = Modifier.weight(1f, fill = false),
                style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.MiddleEllipsis,
            )
            if (sizeBytes != null) {
                Text(
                    text = "\u2022",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    softWrap = false,
                )
                Text(
                    text = formatFileSize(sizeBytes),
                    style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    softWrap = false,
                )
            }
            val buttonBg = if (showCopiedFeedback) {
                PositiveTint.copy(alpha = 0.14f)
            } else {
                MaterialTheme.colorScheme.surface
            }
            val buttonBorder = if (showCopiedFeedback) {
                PositiveTint.copy(alpha = 0.45f)
            } else {
                MaterialTheme.colorScheme.outlineVariant
            }
            val buttonTint = if (showCopiedFeedback) {
                PositiveTint
            } else {
                MaterialTheme.colorScheme.primary
            }
            Surface(
                modifier = Modifier
                    .clip(RoundedCornerShape(6.dp))
                    .clickable {
                        coroutineScope.launch {
                            clipboard.setClipEntry(plainTextClipEntry(path))
                            copyFeedbackCount++
                        }
                    },
                shape = RoundedCornerShape(6.dp),
                color = buttonBg,
                border = BorderStroke(1.dp, buttonBorder),
            ) {
                Box(
                    modifier = Modifier
                        .defaultMinSize(minWidth = 68.dp)
                        .padding(horizontal = 8.dp, vertical = 3.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = if (showCopiedFeedback) "Copied" else "Copy path",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Medium,
                        color = buttonTint,
                        maxLines = 1,
                        softWrap = false,
                    )
                }
            }
        }
    }
}

@Composable
private fun KpiCard(
    label: String,
    value: String,
    subtitle: String,
    modifier: Modifier = Modifier,
    deltaText: String? = null,
    deltaValue: Double? = null,
) {
    Card(
        modifier = modifier,
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
        ),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (deltaText != null && deltaValue != null) {
                    val tint = when {
                        deltaValue > 0.05 -> PositiveTint
                        deltaValue < -0.05 -> ErrorTint
                        else -> MaterialTheme.colorScheme.onSurfaceVariant
                    }
                    Surface(
                        shape = RoundedCornerShape(6.dp),
                        color = tint.copy(alpha = 0.14f),
                    ) {
                        Text(
                            text = deltaText,
                            modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp),
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = tint,
                        )
                    }
                }
            }
            Text(
                text = value,
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun WordRankingCard(
    title: String,
    words: List<WordSpeedSummary>,
    maxCpm: Int,
    barColor: Color,
    modifier: Modifier = Modifier,
) {
    Card(
        modifier = modifier,
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
        ),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
            )

            if (words.isEmpty()) {
                Text(
                    text = "No words match the current filter.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(vertical = 12.dp),
                )
            } else {
                words.forEachIndexed { index, entry ->
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Text(
                                text = "${index + 1}.",
                                modifier = Modifier.width(22.dp),
                                style = MaterialTheme.typography.labelMedium.copy(fontFamily = FontFamily.Monospace),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Text(
                                text = entry.word,
                                modifier = Modifier.weight(1f),
                                style = MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Monospace),
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = "${entry.averageCpm} CPM",
                                style = MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Monospace),
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                        }

                        // Proportional speed bar
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(start = 30.dp)
                                .height(5.dp)
                                .clip(RoundedCornerShape(3.dp))
                                .background(MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f)),
                        ) {
                            val fraction = (entry.averageCpm.toFloat() / maxCpm.toFloat()).coerceIn(0.03f, 1f)
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth(fraction)
                                    .fillMaxHeight()
                                    .clip(RoundedCornerShape(3.dp))
                                    .background(barColor.copy(alpha = 0.78f)),
                            )
                        }

                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(start = 30.dp),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = TypingTestEngine.formatWordDuration(entry.averageDurationMillis),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Text(
                                text = "${entry.occurrences}\u00d7",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            if (entry.totalTypos > 0) {
                                Surface(
                                    shape = RoundedCornerShape(4.dp),
                                    color = ErrorTint.copy(alpha = 0.14f),
                                ) {
                                    Text(
                                        text = "${entry.totalTypos} typo${if (entry.totalTypos == 1) "" else "s"}",
                                        modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = ErrorTint,
                                    )
                                }
                            }
                        }
                    }

                    if (index < words.lastIndex) {
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f))
                    }
                }
            }
        }
    }
}

@Composable
private fun KeyPerformanceCard(
    selectedTab: KeyInsightTab,
    onSelectTab: (KeyInsightTab) -> Unit,
    mostMistyped: List<CharPerformanceSummary>,
    slowest: List<CharPerformanceSummary>,
) {
    val activeItems = if (selectedTab == KeyInsightTab.MOST_MISTYPED) mostMistyped else slowest

    Card(
        modifier = Modifier.fillMaxWidth(),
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
                        text = "Key Performance",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        text = if (selectedTab == KeyInsightTab.MOST_MISTYPED) {
                            "Characters ranked by error rate"
                        } else {
                            "Characters ranked by average keystroke latency"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    KeyInsightTab.entries.forEach { tab ->
                        FilterChip(
                            selected = selectedTab == tab,
                            onClick = { onSelectTab(tab) },
                            label = { Text(tab.label) },
                        )
                    }
                }
            }

            if (activeItems.isEmpty()) {
                Text(
                    text = if (selectedTab == KeyInsightTab.MOST_MISTYPED) {
                        "No typos recorded in this range."
                    } else {
                        "No keystroke latency data recorded in this range."
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(vertical = 8.dp),
                )
            } else {
                val rows = activeItems.chunked(5)
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    rows.forEach { rowItems ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            rowItems.forEach { item ->
                                KeyMetricTile(
                                    modifier = Modifier.weight(1f),
                                    item = item,
                                    tab = selectedTab,
                                )
                            }
                            repeat(5 - rowItems.size) {
                                Spacer(modifier = Modifier.weight(1f))
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun KeyMetricTile(
    item: CharPerformanceSummary,
    tab: KeyInsightTab,
    modifier: Modifier = Modifier,
) {
    val keyLabel = if (item.expectedChar == ' ') "SPC" else item.expectedChar.toString()
    val accent = if (tab == KeyInsightTab.MOST_MISTYPED) ErrorTint else MaterialTheme.colorScheme.primary

    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(10.dp),
        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.85f),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Surface(
                shape = RoundedCornerShape(6.dp),
                color = accent.copy(alpha = 0.14f),
            ) {
                Text(
                    text = keyLabel,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                    style = MaterialTheme.typography.titleMedium.copy(fontFamily = FontFamily.Monospace),
                    fontWeight = FontWeight.Bold,
                    color = accent,
                )
            }
            if (tab == KeyInsightTab.MOST_MISTYPED) {
                Text(
                    text = "${TypingTestEngine.formatAccuracy(item.errorRatePercent)} err",
                    style = MaterialTheme.typography.bodySmall,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    text = "${item.typos}/${item.attempts}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                Text(
                    text = "${item.averageLatencyMillis.roundToInt()} ms",
                    style = MaterialTheme.typography.bodySmall,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    text = "${item.timedHits} hits",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun RecentSessionsCard(
    recentSessions: List<SessionRecord>,
    totalInRange: Int,
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
        ),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Bottom,
            ) {
                Text(
                    text = "Recent Sessions",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    text = "Latest ${recentSessions.size} of $totalInRange",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            // Header row
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                TableCell(text = "Date", modifier = Modifier.weight(1.4f), isHeader = true)
                TableCell(text = "Speed", modifier = Modifier.weight(1.6f), isHeader = true)
                TableCell(text = "Raw", modifier = Modifier.weight(0.7f), isHeader = true, alignEnd = true)
                TableCell(text = "Acc", modifier = Modifier.weight(0.85f), isHeader = true, alignEnd = true)
                TableCell(text = "Consist.", modifier = Modifier.weight(0.9f), isHeader = true, alignEnd = true)
                TableCell(text = "Length", modifier = Modifier.weight(1.1f), isHeader = true, alignEnd = true)
                TableCell(text = "Typos / BS", modifier = Modifier.weight(1.0f), isHeader = true, alignEnd = true)
                TableCell(text = "Time", modifier = Modifier.weight(0.8f), isHeader = true, alignEnd = true)
            }
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

            recentSessions.forEachIndexed { index, session ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    TableCell(
                        text = formatSessionTimestamp(session.completedAtEpochMs),
                        modifier = Modifier.weight(1.4f),
                    )
                    TableCell(
                        text = "${session.charsPerMinute} CPM (${TypingTestEngine.formatOneDecimal(session.wordsPerMinute)} WPM)",
                        modifier = Modifier.weight(1.6f),
                        fontWeight = FontWeight.SemiBold,
                    )
                    TableCell(
                        text = "${session.rawCharsPerMinute}",
                        modifier = Modifier.weight(0.7f),
                        alignEnd = true,
                    )
                    TableCell(
                        text = TypingTestEngine.formatAccuracy(session.accuracyPercent),
                        modifier = Modifier.weight(0.85f),
                        alignEnd = true,
                    )
                    TableCell(
                        text = TypingTestEngine.formatAccuracy(session.consistencyPercent),
                        modifier = Modifier.weight(0.9f),
                        alignEnd = true,
                    )
                    TableCell(
                        text = "${session.completedChars}c / ${session.wordCount}w",
                        modifier = Modifier.weight(1.1f),
                        alignEnd = true,
                    )
                    TableCell(
                        text = "${session.typoCount} / ${session.backspaceCount}",
                        modifier = Modifier.weight(1.0f),
                        alignEnd = true,
                        color = if (session.typoCount > 0) ErrorTint else MaterialTheme.colorScheme.onSurface,
                    )
                    TableCell(
                        text = TypingTestEngine.formatDurationSeconds(session.elapsedMillis),
                        modifier = Modifier.weight(0.8f),
                        alignEnd = true,
                    )
                }
                if (index < recentSessions.lastIndex) {
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f))
                }
            }
        }
    }
}

@Composable
private fun TableCell(
    text: String,
    modifier: Modifier = Modifier,
    isHeader: Boolean = false,
    alignEnd: Boolean = false,
    fontWeight: FontWeight = if (isHeader) FontWeight.SemiBold else FontWeight.Normal,
    color: Color = if (isHeader) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
) {
    Text(
        text = text,
        modifier = modifier,
        style = if (isHeader) {
            MaterialTheme.typography.labelSmall
        } else {
            MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace)
        },
        fontWeight = fontWeight,
        color = color,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        textAlign = if (alignEnd) TextAlign.End else TextAlign.Start,
    )
}
