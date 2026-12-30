package absaliks.typo

import absaliks.typo.stats.InMemoryStatsRepository
import absaliks.typo.stats.StatsRange
import absaliks.typo.stats.StatsRepository
import absaliks.typo.stats.StatsScreen
import absaliks.typo.stats.StatsSnapshot
import absaliks.typo.stats.WordRankingFilter
import absaliks.typo.stats.currentEpochMillis
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeContentPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.lightColorScheme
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
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlin.random.Random
import kotlin.time.TimeSource

private enum class AppView {
    TEST,
    STATS,
}

private val ErrorRed = Color(0xFFD32F2F)
private val BestGreen = Color(0xFF2E7D32)

private val TypingTestColorScheme = lightColorScheme(
    error = ErrorRed,
)

private inline fun <T> runSuspendCatching(block: () -> T): Result<T> = try {
    Result.success(block())
} catch (e: CancellationException) {
    throw e
} catch (e: Throwable) {
    Result.failure(e)
}

@Composable
fun App(
    loadLines: suspend () -> List<String> = ::loadTextLines,
    random: Random = Random.Default,
    statsRepository: StatsRepository? = null,
) {
    val repository = statsRepository ?: remember { InMemoryStatsRepository() }
    val coroutineScope = rememberCoroutineScope()

    MaterialTheme(colorScheme = TypingTestColorScheme) {
        val timeOrigin = remember { TimeSource.Monotonic.markNow() }
        fun nowMillis(): Long = timeOrigin.elapsedNow().inWholeMilliseconds

        var lines by remember { mutableStateOf<List<String>?>(null) }
        var loadError by remember { mutableStateOf<String?>(null) }
        var sessionState by remember { mutableStateOf<TypingTestState?>(null) }

        var activeView by remember { mutableStateOf(AppView.TEST) }
        var statsRange by remember { mutableStateOf(StatsRange.ALL_TIME) }
        var wordFilter by remember { mutableStateOf(WordRankingFilter()) }
        var statsSnapshot by remember { mutableStateOf<StatsSnapshot?>(null) }
        var statsLoading by remember { mutableStateOf(false) }
        var statsError by remember { mutableStateOf<String?>(null) }
        var statsRevision by remember { mutableStateOf(0) }
        var allTimeSessionCount by remember { mutableStateOf(0) }
        var allTimeBestCpm by remember { mutableStateOf<Int?>(null) }
        var lastSessionPersonalBest by remember { mutableStateOf(false) }
        var lastSavedSessionId by remember { mutableStateOf<Int?>(null) }
        var lastSaveDeferred by remember { mutableStateOf<Deferred<Long?>?>(null) }
        var lastSessionDiscarded by remember { mutableStateOf(false) }
        var isDiscardingResult by remember { mutableStateOf(false) }

        fun switchView(target: AppView) {
            if (target == AppView.STATS && activeView == AppView.TEST) {
                val current = sessionState
                if (current != null && current.status == TypingTestStatus.RUNNING) {
                    sessionState = TypingTestEngine.createSession(
                        line = current.sourceLine,
                        sessionId = current.sessionId + 1,
                    )
                    lastSessionPersonalBest = false
                    lastSaveDeferred = null
                    lastSessionDiscarded = false
                    isDiscardingResult = false
                }
            }
            activeView = target
        }

        LaunchedEffect(loadLines) {
            runSuspendCatching { loadLines() }
                .onSuccess { loaded ->
                    if (loaded.isEmpty()) {
                        loadError = "texts.txt is empty."
                    } else {
                        lines = loaded
                        loadError = null
                        val firstLine = TypingTestEngine.pickRandomLine(loaded, null, random)
                        sessionState = TypingTestEngine.createSession(firstLine, sessionId = 1)
                    }
                }
                .onFailure { error ->
                    loadError = error.message ?: "Failed to load texts.txt."
                }
        }

        LaunchedEffect(repository) {
            runSuspendCatching {
                repository.getAllTimeSessionCount() to repository.getAllTimeBestCpm()
            }.onSuccess { [count, best] ->
                allTimeSessionCount = count
                allTimeBestCpm = best
            }.onFailure { error ->
                statsError = error.message ?: "Failed to load statistics metadata."
            }
        }

        LaunchedEffect(activeView, statsRange, wordFilter, statsRevision, repository) {
            if (activeView != AppView.STATS) return@LaunchedEffect
            statsLoading = true
            runSuspendCatching {
                repository.loadStats(range = statsRange, wordFilter = wordFilter)
            }.onSuccess { loaded ->
                statsSnapshot = loaded
                allTimeSessionCount = loaded.allTimeSessionCount
                allTimeBestCpm = if (loaded.allTimeSessionCount == 0) null else loaded.allTimeBestCpm
                statsError = null
            }.onFailure { error ->
                statsError = error.message ?: "Failed to load statistics."
            }
            statsLoading = false
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.background)
                .safeContentPadding()
                .padding(horizontal = 24.dp, vertical = 18.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            AppHeaderBar(
                activeView = activeView,
                sessionCount = allTimeSessionCount,
                onSelectView = ::switchView,
            )

            Spacer(modifier = Modifier.height(16.dp))

            when (activeView) {
                AppView.STATS -> {
                    StatsScreen(
                        snapshot = statsSnapshot,
                        databasePath = repository.databasePath,
                        isLoading = statsLoading,
                        errorMessage = statsError,
                        selectedRange = statsRange,
                        wordFilter = wordFilter,
                        onSelectRange = { statsRange = it },
                        onUpdateWordFilter = { wordFilter = it },
                        onClearStats = {
                            coroutineScope.launch {
                                runSuspendCatching { repository.clearAll() }
                                    .onSuccess {
                                        allTimeSessionCount = 0
                                        allTimeBestCpm = null
                                        lastSessionPersonalBest = false
                                        lastSaveDeferred = null
                                        lastSessionDiscarded = sessionState?.status == TypingTestStatus.FINISHED
                                        isDiscardingResult = false
                                        statsSnapshot = null
                                        statsError = null
                                        statsRevision++
                                    }
                                    .onFailure { error ->
                                        statsError = error.message ?: "Failed to clear statistics."
                                    }
                            }
                        },
                        onStartTyping = { switchView(AppView.TEST) },
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth(),
                    )
                }

                AppView.TEST -> {
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth(),
                        contentAlignment = Alignment.Center,
                    ) {
                        val currentState = sessionState
                        val currentLines = lines
                        val currentError = loadError

                        when {
                            currentError != null -> {
                                Text(
                                    text = currentError,
                                    color = ErrorRed,
                                    style = MaterialTheme.typography.bodyLarge,
                                )
                            }

                            currentState == null || currentLines == null -> {
                                Column(
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(12.dp),
                                ) {
                                    CircularProgressIndicator()
                                    Text(
                                        text = "Loading texts...",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }

                            else -> {
                                TypingTestContent(
                                    state = currentState,
                                    isNewPersonalBest = lastSessionPersonalBest,
                                    isResultDiscarded = lastSessionDiscarded,
                                    isDiscardingResult = isDiscardingResult,
                                    onInputChange = { newInput ->
                                        val updated = TypingTestEngine.onInputChanged(
                                            state = currentState,
                                            rawNewInput = newInput,
                                            nowMillis = nowMillis(),
                                        )
                                        sessionState = updated
                                        if (
                                            currentState.status != TypingTestStatus.FINISHED &&
                                            updated.status == TypingTestStatus.FINISHED &&
                                            updated.sessionId != lastSavedSessionId
                                        ) {
                                            lastSavedSessionId = updated.sessionId
                                            lastSessionDiscarded = false
                                            isDiscardingResult = false
                                            val finishedStats = updated.stats
                                            if (finishedStats != null) {
                                                val previousBest = allTimeBestCpm
                                                lastSessionPersonalBest =
                                                    previousBest != null && finishedStats.charsPerMinute > previousBest
                                                val completedAt = currentEpochMillis()
                                                lastSaveDeferred = coroutineScope.async {
                                                    var savedRecordId: Long? = null
                                                    runSuspendCatching {
                                                        savedRecordId = repository.recordSession(
                                                            completedAtEpochMs = completedAt,
                                                            sourceLine = updated.sourceLine,
                                                            stats = finishedStats,
                                                        )
                                                        repository.getAllTimeSessionCount() to repository.getAllTimeBestCpm()
                                                    }.onSuccess { [count, best] ->
                                                        allTimeSessionCount = count
                                                        allTimeBestCpm = best
                                                        statsError = null
                                                        statsRevision++
                                                    }.onFailure { error ->
                                                        statsError = error.message ?: "Failed to save session stats."
                                                    }
                                                    savedRecordId
                                                }
                                            } else {
                                                lastSaveDeferred = null
                                            }
                                        }
                                    },
                                    onNewTest = {
                                        lastSessionPersonalBest = false
                                        lastSaveDeferred = null
                                        lastSessionDiscarded = false
                                        isDiscardingResult = false
                                        val nextLine = TypingTestEngine.pickRandomLine(
                                            lines = currentLines,
                                            excludeLine = currentState.sourceLine,
                                            random = random,
                                        )
                                        sessionState = TypingTestEngine.createSession(
                                            line = nextLine,
                                            sessionId = currentState.sessionId + 1,
                                        )
                                    },
                                    onDiscardResult = {
                                        if (!lastSessionDiscarded && !isDiscardingResult) {
                                            val targetSessionId = currentState.sessionId
                                            val saveDeferred = lastSaveDeferred
                                            isDiscardingResult = true
                                            coroutineScope.launch {
                                                val recordId = saveDeferred?.await()
                                                if (recordId != null) {
                                                    runSuspendCatching {
                                                        repository.deleteSession(recordId)
                                                        repository.getAllTimeSessionCount() to repository.getAllTimeBestCpm()
                                                    }.onSuccess { [count, best] ->
                                                        allTimeSessionCount = count
                                                        allTimeBestCpm = best
                                                        statsError = null
                                                        statsRevision++
                                                        if (sessionState?.sessionId == targetSessionId) {
                                                            lastSaveDeferred = null
                                                            lastSessionPersonalBest = false
                                                            lastSessionDiscarded = true
                                                        }
                                                    }.onFailure { error ->
                                                        statsError = error.message ?: "Failed to discard session stats."
                                                    }
                                                } else if (sessionState?.sessionId == targetSessionId) {
                                                    lastSaveDeferred = null
                                                    lastSessionPersonalBest = false
                                                    lastSessionDiscarded = true
                                                }
                                                if (sessionState?.sessionId == targetSessionId) {
                                                    isDiscardingResult = false
                                                }
                                            }
                                        }
                                    },
                                    onViewStats = { switchView(AppView.STATS) },
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun AppHeaderBar(
    activeView: AppView,
    sessionCount: Int,
    onSelectView: (AppView) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .widthIn(max = 940.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.Bottom,
        ) {
            Text(
                text = "Typo",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onBackground,
            )
            Text(
                text = if (activeView == AppView.TEST) "Typing Test" else "Statistics",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        Surface(
            shape = RoundedCornerShape(10.dp),
            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)),
        ) {
            Row(
                modifier = Modifier.padding(3.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                ViewTogglePill(
                    label = "Test",
                    selected = activeView == AppView.TEST,
                    onClick = { onSelectView(AppView.TEST) },
                )
                ViewTogglePill(
                    label = if (sessionCount > 0) "Stats ($sessionCount)" else "Stats",
                    selected = activeView == AppView.STATS,
                    onClick = { onSelectView(AppView.STATS) },
                )
            }
        }
    }
}

@Composable
private fun ViewTogglePill(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val bgColor = if (selected) MaterialTheme.colorScheme.surface else Color.Transparent
    val textColor = if (selected) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(8.dp))
            .background(bgColor)
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 6.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
            color = textColor,
        )
    }
}

@Composable
private fun TypingTestContent(
    state: TypingTestState,
    isNewPersonalBest: Boolean,
    isResultDiscarded: Boolean,
    isDiscardingResult: Boolean,
    onInputChange: (String) -> Unit,
    onNewTest: () -> Unit,
    onDiscardResult: () -> Unit,
    onViewStats: () -> Unit,
) {
    val focusRequester = remember { FocusRequester() }
    val targetCardInteractionSource = remember { MutableInteractionSource() }

    LaunchedEffect(state.sessionId) {
        focusRequester.requestFocus()
    }

    val statusText = when (state.status) {
        TypingTestStatus.IDLE -> "Press any key to start"
        TypingTestStatus.RUNNING -> "Words: ${state.currentWordIndex}/${state.words.size}  \u2022  Typos: ${state.typoCount}"
        TypingTestStatus.FINISHED -> if (isResultDiscarded) "Result discarded" else "Exercise complete"
    }

    val currentWord = state.currentWord
    val primaryColor = MaterialTheme.colorScheme.primary
    val onSurfaceColor = MaterialTheme.colorScheme.onSurface
    val upcomingColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.65f)

    val targetAnnotatedText = remember(
        state.currentWordIndex,
        state.words,
        state.input,
        state.isError,
        primaryColor,
        onSurfaceColor,
        upcomingColor,
    ) {
        buildAnnotatedString {
            if (currentWord != null) {
                if (state.isError) {
                    withStyle(SpanStyle(color = ErrorRed, fontWeight = FontWeight.SemiBold)) {
                        append(currentWord)
                    }
                } else {
                    val matchedLen = state.input.length.coerceAtMost(currentWord.length)
                    if (matchedLen > 0) {
                        withStyle(SpanStyle(color = primaryColor, fontWeight = FontWeight.SemiBold)) {
                            append(currentWord.substring(0, matchedLen))
                        }
                    }
                    if (matchedLen < currentWord.length) {
                        withStyle(SpanStyle(color = onSurfaceColor, fontWeight = FontWeight.SemiBold)) {
                            append(currentWord.substring(matchedLen))
                        }
                    }
                }

                val upcomingWords = state.remainingWords.drop(1)
                if (upcomingWords.isNotEmpty()) {
                    withStyle(SpanStyle(color = upcomingColor)) {
                        append(" ")
                        append(upcomingWords.joinToString(" "))
                    }
                }
            }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .widthIn(max = 860.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.Bottom,
        ) {
            Text(
                text = "Typing Test",
                style = MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onBackground,
            )
            Text(
                text = statusText,
                style = MaterialTheme.typography.bodyMedium,
                color = if (state.isError) ErrorRed else MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        Spacer(modifier = Modifier.height(12.dp))

        LinearProgressIndicator(
            progress = { state.progress },
            modifier = Modifier.fillMaxWidth(),
        )

        Spacer(modifier = Modifier.height(28.dp))

        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(
                    interactionSource = targetCardInteractionSource,
                    indication = null,
                    onClick = { focusRequester.requestFocus() },
                ),
            shape = RoundedCornerShape(12.dp),
            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
            border = BorderStroke(
                width = 1.dp,
                color = if (state.isError) ErrorRed.copy(alpha = 0.6f) else MaterialTheme.colorScheme.outlineVariant,
            ),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 18.dp)
                    .heightIn(min = 34.dp),
                contentAlignment = Alignment.CenterStart,
            ) {
                Text(
                    text = targetAnnotatedText,
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Clip,
                    style = TextStyle(
                        fontFamily = FontFamily.Monospace,
                        fontSize = 24.sp,
                    ),
                )
            }
        }

        Spacer(modifier = Modifier.height(12.dp))

        OutlinedTextField(
            value = state.input,
            onValueChange = onInputChange,
            modifier = Modifier
                .fillMaxWidth()
                .focusRequester(focusRequester),
            singleLine = true,
            readOnly = state.status == TypingTestStatus.FINISHED,
            isError = state.isError,
            textStyle = TextStyle(
                fontFamily = FontFamily.Monospace,
                fontSize = 22.sp,
                color = if (state.isError) ErrorRed else MaterialTheme.colorScheme.onSurface,
            ),
            placeholder = if (state.status == TypingTestStatus.IDLE) {
                {
                    Text(
                        text = "Start typing...",
                        style = TextStyle(
                            fontFamily = FontFamily.Monospace,
                            fontSize = 22.sp,
                        ),
                    )
                }
            } else {
                null
            },
            colors = OutlinedTextFieldDefaults.colors(
                errorTextColor = ErrorRed,
                errorBorderColor = ErrorRed,
                errorCursorColor = ErrorRed,
            ),
        )

        val stats = state.stats
        if (stats != null) {
            Spacer(modifier = Modifier.height(24.dp))
            ResultsCard(
                stats = stats,
                isNewPersonalBest = isNewPersonalBest,
                isDiscarded = isResultDiscarded,
            )
        }

        Spacer(modifier = Modifier.height(24.dp))

        Row(
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Button(
                onClick = {
                    onNewTest()
                    focusRequester.requestFocus()
                },
            ) {
                Text(text = "New Test")
            }

            if (stats != null) {
                OutlinedButton(onClick = onViewStats) {
                    Text(text = "View Stats")
                }
                TextButton(
                    onClick = onDiscardResult,
                    enabled = !isResultDiscarded && !isDiscardingResult,
                    colors = ButtonDefaults.textButtonColors(contentColor = ErrorRed),
                ) {
                    Text(text = if (isResultDiscarded) "Discarded" else "Discard Result")
                }
            }
        }
    }
}

@Composable
private fun ResultsCard(
    stats: TypingTestStats,
    isNewPersonalBest: Boolean,
    isDiscarded: Boolean,
) {
    val timedWords = remember(stats.wordResults) {
        stats.wordResults.filter { it.durationMillis > 0L && it.effectiveChars > 0 }
    }
    val fastestWord = remember(timedWords) { timedWords.maxByOrNull { it.charsPerMinute } }
    val slowestWord = remember(timedWords) { timedWords.minByOrNull { it.charsPerMinute } }

    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
        ),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp, vertical = 18.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            if (isDiscarded) {
                Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                    Surface(
                        shape = RoundedCornerShape(6.dp),
                        color = ErrorRed.copy(alpha = 0.12f),
                    ) {
                        Text(
                            text = "Result discarded",
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 3.dp),
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = ErrorRed,
                        )
                    }
                }
            } else if (isNewPersonalBest) {
                Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                    Surface(
                        shape = RoundedCornerShape(6.dp),
                        color = BestGreen.copy(alpha = 0.14f),
                    ) {
                        Text(
                            text = "New Personal Best!",
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 3.dp),
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = BestGreen,
                        )
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceEvenly,
            ) {
                MetricTile(value = "${stats.charsPerMinute} CPM", label = "Chars / min")
                MetricTile(
                    value = TypingTestEngine.formatOneDecimal(stats.wordsPerMinute),
                    label = "WPM",
                )
                MetricTile(
                    value = TypingTestEngine.formatAccuracy(stats.accuracyPercent),
                    label = "Accuracy",
                )
                MetricTile(
                    value = TypingTestEngine.formatAccuracy(stats.consistencyPercent),
                    label = "Consistency",
                )
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceEvenly,
            ) {
                CompactMetricTile(value = "${stats.rawCharsPerMinute} CPM", label = "Raw CPM")
                CompactMetricTile(value = "${stats.burstCharsPerMinute} CPM", label = "Burst CPM")
                CompactMetricTile(
                    value = "${stats.completedChars} chars / ${stats.wordCount} words",
                    label = "Length",
                )
                CompactMetricTile(
                    value = "${stats.typoCount} / ${stats.backspaceCount}",
                    label = "Typos / BS",
                )
                CompactMetricTile(
                    value = TypingTestEngine.formatDurationSeconds(stats.elapsedMillis),
                    label = "Time",
                )
            }

            if (fastestWord != null && slowestWord != null) {
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = buildAnnotatedString {
                            withStyle(SpanStyle(color = MaterialTheme.colorScheme.onSurfaceVariant)) {
                                append("Fastest: ")
                            }
                            withStyle(SpanStyle(fontFamily = FontFamily.Monospace, fontWeight = FontWeight.SemiBold)) {
                                append(fastestWord.normalizedWord)
                            }
                            withStyle(SpanStyle(color = BestGreen)) {
                                append(" (${fastestWord.charsPerMinute} CPM)")
                            }
                            withStyle(SpanStyle(color = MaterialTheme.colorScheme.onSurfaceVariant)) {
                                append("   \u2022   Slowest: ")
                            }
                            withStyle(SpanStyle(fontFamily = FontFamily.Monospace, fontWeight = FontWeight.SemiBold)) {
                                append(slowestWord.normalizedWord)
                            }
                            withStyle(SpanStyle(color = MaterialTheme.colorScheme.onSurfaceVariant)) {
                                append(" (${slowestWord.charsPerMinute} CPM)")
                            }
                        },
                        style = MaterialTheme.typography.bodySmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

@Composable
private fun MetricTile(
    value: String,
    label: String,
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text(
            text = value,
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onSurface,
        )
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun CompactMetricTile(
    value: String,
    label: String,
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Text(
            text = value,
            style = MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Monospace),
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurface,
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Preview
@Composable
private fun AppPreview() {
    App(
        loadLines = {
            listOf(
                "Behind every man now alive stand thirty ghosts, for that is the ratio by which the dead outnumber the living.",
            )
        },
    )
}
