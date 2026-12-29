package absaliks.typo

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
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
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
import kotlin.random.Random
import kotlin.time.TimeSource

private val ErrorRed = Color(0xFFD32F2F)

private val TypingTestColorScheme = lightColorScheme(
    error = ErrorRed,
)

@Composable
fun App(
    loadLines: suspend () -> List<String> = ::loadTextLines,
    random: Random = Random.Default,
) {
    MaterialTheme(colorScheme = TypingTestColorScheme) {
        val timeOrigin = remember { TimeSource.Monotonic.markNow() }
        fun nowMillis(): Long = timeOrigin.elapsedNow().inWholeMilliseconds

        var lines by remember { mutableStateOf<List<String>?>(null) }
        var loadError by remember { mutableStateOf<String?>(null) }
        var sessionState by remember { mutableStateOf<TypingTestState?>(null) }

        LaunchedEffect(loadLines) {
            runCatching { loadLines() }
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

        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.background)
                .safeContentPadding()
                .padding(24.dp),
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
                        onInputChange = { newInput ->
                            sessionState = TypingTestEngine.onInputChanged(
                                state = currentState,
                                rawNewInput = newInput,
                                nowMillis = nowMillis(),
                            )
                        },
                        onRestart = {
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
                    )
                }
            }
        }
    }
}

@Composable
private fun TypingTestContent(
    state: TypingTestState,
    onInputChange: (String) -> Unit,
    onRestart: () -> Unit,
) {
    val focusRequester = remember { FocusRequester() }
    val targetCardInteractionSource = remember { MutableInteractionSource() }

    LaunchedEffect(state.sessionId) {
        focusRequester.requestFocus()
    }

    val statusText = when (state.status) {
        TypingTestStatus.IDLE -> "Press any key to start"
        TypingTestStatus.RUNNING -> "Words: ${state.currentWordIndex}/${state.words.size}  \u2022  Typos: ${state.typoCount}"
        TypingTestStatus.FINISHED -> "Exercise complete"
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
            ResultsCard(stats = stats)
        }

        Spacer(modifier = Modifier.height(24.dp))

        Button(
            onClick = {
                onRestart()
                focusRequester.requestFocus()
            },
        ) {
            Text(text = "Restart")
        }
    }
}

@Composable
private fun ResultsCard(stats: TypingTestStats) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
        ),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp, vertical = 20.dp),
            horizontalArrangement = Arrangement.SpaceEvenly,
        ) {
            MetricTile(value = "${stats.charsPerMinute} CPM", label = "Chars / min")
            MetricTile(
                value = TypingTestEngine.formatAccuracy(stats.accuracyPercent),
                label = "Accuracy",
            )
            MetricTile(value = "${stats.typoCount}", label = "Typos")
            MetricTile(
                value = TypingTestEngine.formatDurationSeconds(stats.elapsedMillis),
                label = "Time",
            )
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
