package absaliks.typo

import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sqrt
import kotlin.random.Random

enum class TypingTestStatus {
    IDLE,
    RUNNING,
    FINISHED,
}

data class WordTypingResult(
    val wordIndex: Int,
    val rawWord: String,
    val normalizedWord: String,
    val charCount: Int,
    val effectiveChars: Int,
    val durationMillis: Long,
    val charsPerMinute: Int,
    val typoCount: Int,
    val backspaceCount: Int,
)

data class CharTypingResult(
    val expectedChar: Char,
    val attempts: Int,
    val typos: Int,
    val totalLatencyMillis: Long,
    val timedHits: Int,
)

data class TypingTestStats(
    val charsPerMinute: Int,
    val accuracyPercent: Double,
    val typoCount: Int,
    val totalKeystrokes: Int,
    val elapsedMillis: Long,
    val completedChars: Int,
    val wordsPerMinute: Double = charsPerMinute / 5.0,
    val rawCharsPerMinute: Int = charsPerMinute,
    val burstCharsPerMinute: Int = charsPerMinute,
    val wordCount: Int = 0,
    val backspaceCount: Int = 0,
    val deletedChars: Int = 0,
    val errorWordCount: Int = 0,
    val consistencyPercent: Double = 100.0,
    val avgInterKeyMillis: Double = 0.0,
    val maxPauseMillis: Long = 0L,
    val wordResults: List<WordTypingResult> = emptyList(),
    val charResults: List<CharTypingResult> = emptyList(),
)

data class TypingTestState(
    val sessionId: Int = 0,
    val sourceLine: String = "",
    val words: List<String> = emptyList(),
    val currentWordIndex: Int = 0,
    val input: String = "",
    val status: TypingTestStatus = TypingTestStatus.IDLE,
    val typoCount: Int = 0,
    val totalKeystrokes: Int = 0,
    val startTimeMillis: Long? = null,
    val endTimeMillis: Long? = null,
    val backspaceCount: Int = 0,
    val deletedChars: Int = 0,
    val lastKeystrokeMillis: Long? = null,
    val currentWordStartMillis: Long? = null,
    val currentWordTypos: Int = 0,
    val currentWordBackspaces: Int = 0,
    val wordResults: List<WordTypingResult> = emptyList(),
    val interKeyIntervals: List<Long> = emptyList(),
    val charAccums: Map<Char, CharTypingResult> = emptyMap(),
) {
    val currentWord: String?
        get() = words.getOrNull(currentWordIndex)

    val remainingWords: List<String>
        get() = if (currentWordIndex < words.size) words.subList(currentWordIndex, words.size) else emptyList()

    val isError: Boolean
        get() = currentWord?.let { !it.startsWith(input) } ?: false

    val targetLength: Int
        get() = if (words.isEmpty()) 0 else words.sumOf { it.length } + (words.size - 1)

    val progress: Float
        get() = if (words.isEmpty()) 0f else currentWordIndex.toFloat() / words.size.toFloat()

    val stats: TypingTestStats?
        get() {
            if (status != TypingTestStatus.FINISHED) return null
            val elapsedMillis = ((endTimeMillis ?: 0L) - (startTimeMillis ?: 0L)).coerceAtLeast(0L)
            val completedChars = targetLength
            val charsPerMinute = TypingTestEngine.computeCpm(completedChars, elapsedMillis)
            val rawCharsPerMinute = TypingTestEngine.computeCpm(totalKeystrokes, elapsedMillis)
            val accuracyPercent = if (totalKeystrokes == 0) {
                100.0
            } else {
                ((totalKeystrokes - typoCount).coerceAtLeast(0).toDouble() / totalKeystrokes) * 100.0
            }
            val validWords = wordResults.filter { it.durationMillis > 0L && it.effectiveChars > 0 }
            val burstCharsPerMinute = if (validWords.isEmpty()) {
                charsPerMinute
            } else {
                val windowSize = minOf(3, validWords.size)
                var maxWindowCpm = 0
                for (start in 0..(validWords.size - windowSize)) {
                    var sumChars = 0
                    var sumDuration = 0L
                    for (offset in 0 until windowSize) {
                        val word = validWords[start + offset]
                        sumChars += word.effectiveChars
                        sumDuration += word.durationMillis
                    }
                    val windowCpm = TypingTestEngine.computeCpm(sumChars, sumDuration)
                    if (windowCpm > maxWindowCpm) {
                        maxWindowCpm = windowCpm
                    }
                }
                maxOf(charsPerMinute, maxWindowCpm)
            }
            val consistencyPercent = computeConsistencyPercent(validWords.map { it.charsPerMinute.toDouble() })
            val avgInterKeyMillis = if (interKeyIntervals.isEmpty()) 0.0 else interKeyIntervals.average()
            val maxPauseMillis = interKeyIntervals.maxOrNull() ?: 0L
            val errorWordCount = wordResults.count { it.typoCount > 0 }

            return TypingTestStats(
                charsPerMinute = charsPerMinute,
                accuracyPercent = accuracyPercent,
                typoCount = typoCount,
                totalKeystrokes = totalKeystrokes,
                elapsedMillis = elapsedMillis,
                completedChars = completedChars,
                wordsPerMinute = charsPerMinute / 5.0,
                rawCharsPerMinute = rawCharsPerMinute,
                burstCharsPerMinute = burstCharsPerMinute,
                wordCount = words.size,
                backspaceCount = backspaceCount,
                deletedChars = deletedChars,
                errorWordCount = errorWordCount,
                consistencyPercent = consistencyPercent,
                avgInterKeyMillis = avgInterKeyMillis,
                maxPauseMillis = maxPauseMillis,
                wordResults = wordResults,
                charResults = charAccums.values.sortedBy { it.expectedChar },
            )
        }

    private fun computeConsistencyPercent(cpms: List<Double>): Double {
        if (cpms.size <= 1) return 100.0
        val mean = cpms.average()
        if (mean <= 0.0) return 0.0
        val variance = cpms.sumOf { (it - mean) * (it - mean) } / cpms.size
        val stdDev = sqrt(variance)
        return (100.0 * (1.0 - stdDev / mean)).coerceIn(0.0, 100.0)
    }
}

object TypingTestEngine {
    private val whitespaceRegex = Regex("\\s+")

    internal fun computeCpm(chars: Int, durationMillis: Long): Int {
        if (chars <= 0 || durationMillis <= 0L) return 0
        return (chars * 60_000.0 / durationMillis).roundToInt()
    }

    fun normalizeWord(rawWord: String): String {
        val trimmed = rawWord
            .dropWhile { !it.isLetterOrDigit() }
            .dropLastWhile { !it.isLetterOrDigit() }
        val normalized = trimmed.lowercase()
        return normalized.ifBlank { rawWord.lowercase() }
    }

    fun createSession(line: String, sessionId: Int = 0): TypingTestState {
        val trimmed = line.trim()
        val words = if (trimmed.isEmpty()) {
            emptyList()
        } else {
            trimmed.split(whitespaceRegex).filter { it.isNotEmpty() }
        }
        return TypingTestState(
            sessionId = sessionId,
            sourceLine = line,
            words = words,
        )
    }

    fun pickRandomLine(
        lines: List<String>,
        excludeLine: String? = null,
        random: Random = Random.Default,
    ): String {
        if (lines.isEmpty()) return ""
        if (lines.size == 1 || excludeLine == null) {
            return lines[random.nextInt(lines.size)]
        }
        val candidates = lines.filter { it != excludeLine }
        if (candidates.isEmpty()) return lines[random.nextInt(lines.size)]
        return candidates[random.nextInt(candidates.size)]
    }

    fun onInputChanged(
        state: TypingTestState,
        rawNewInput: String,
        nowMillis: Long,
    ): TypingTestState {
        val currentWord = state.currentWord ?: return state
        if (state.status == TypingTestStatus.FINISHED) return state

        val newInput = rawNewInput.replace("\r", "").replace("\n", "")
        val oldInput = state.input
        if (newInput == oldInput) return state

        val startedAt = state.startTimeMillis ?: nowMillis

        var prefixLen = 0
        val minLen = minOf(oldInput.length, newInput.length)
        while (prefixLen < minLen && oldInput[prefixLen] == newInput[prefixLen]) {
            prefixLen++
        }

        var suffixLen = 0
        while (
            suffixLen < oldInput.length - prefixLen &&
            suffixLen < newInput.length - prefixLen &&
            oldInput[oldInput.length - 1 - suffixLen] == newInput[newInput.length - 1 - suffixLen]
        ) {
            suffixLen++
        }

        val insertedStart = prefixLen
        val insertedEnd = newInput.length - suffixLen
        val addedKeystrokes = (insertedEnd - insertedStart).coerceAtLeast(0)
        val deletedCount = (oldInput.length - prefixLen - suffixLen).coerceAtLeast(0)
        val addedBackspaces = if (deletedCount > 0) 1 else 0
        val deltaMillis = state.lastKeystrokeMillis?.let { (nowMillis - it).coerceAtLeast(0L) }
        val updatedIntervals = if (deltaMillis != null) {
            state.interKeyIntervals + deltaMillis
        } else {
            state.interKeyIntervals
        }
        val wordStartMillis = state.currentWordStartMillis ?: startedAt
        val updatedCharAccums = accumulateChars(
            existing = state.charAccums,
            currentWord = currentWord,
            newInput = newInput,
            insertedStart = insertedStart,
            insertedEnd = insertedEnd,
            addedKeystrokes = addedKeystrokes,
            deltaMillis = deltaMillis,
        )
        val isLastWord = state.currentWordIndex == state.words.lastIndex

        if (!isLastWord && newInput == "$currentWord ") {
            val duration = (nowMillis - wordStartMillis).coerceAtLeast(0L)
            val effectiveChars = if (state.currentWordIndex == 0) {
                currentWord.length
            } else {
                currentWord.length + 1
            }
            val wordResult = WordTypingResult(
                wordIndex = state.currentWordIndex,
                rawWord = currentWord,
                normalizedWord = normalizeWord(currentWord),
                charCount = currentWord.length,
                effectiveChars = effectiveChars,
                durationMillis = duration,
                charsPerMinute = computeCpm(effectiveChars, duration),
                typoCount = state.currentWordTypos,
                backspaceCount = state.currentWordBackspaces + addedBackspaces,
            )
            return state.copy(
                currentWordIndex = state.currentWordIndex + 1,
                input = "",
                status = TypingTestStatus.RUNNING,
                totalKeystrokes = state.totalKeystrokes + addedKeystrokes,
                startTimeMillis = startedAt,
                backspaceCount = state.backspaceCount + addedBackspaces,
                deletedChars = state.deletedChars + deletedCount,
                lastKeystrokeMillis = nowMillis,
                currentWordStartMillis = nowMillis,
                currentWordTypos = 0,
                currentWordBackspaces = 0,
                wordResults = state.wordResults + wordResult,
                interKeyIntervals = updatedIntervals,
                charAccums = updatedCharAccums,
            )
        }

        if (isLastWord && (newInput == currentWord || newInput == "$currentWord ")) {
            val endedWithSpace = newInput == "$currentWord "
            val duration = (nowMillis - wordStartMillis).coerceAtLeast(0L)
            val effectiveChars = when {
                state.words.size == 1 -> if (endedWithSpace) currentWord.length else (currentWord.length - 1).coerceAtLeast(0)
                endedWithSpace -> currentWord.length + 1
                else -> currentWord.length
            }
            val wordResult = WordTypingResult(
                wordIndex = state.currentWordIndex,
                rawWord = currentWord,
                normalizedWord = normalizeWord(currentWord),
                charCount = currentWord.length,
                effectiveChars = effectiveChars,
                durationMillis = duration,
                charsPerMinute = computeCpm(effectiveChars, duration),
                typoCount = state.currentWordTypos,
                backspaceCount = state.currentWordBackspaces + addedBackspaces,
            )
            return state.copy(
                currentWordIndex = state.words.size,
                input = "",
                status = TypingTestStatus.FINISHED,
                totalKeystrokes = state.totalKeystrokes + addedKeystrokes,
                startTimeMillis = startedAt,
                endTimeMillis = nowMillis,
                backspaceCount = state.backspaceCount + addedBackspaces,
                deletedChars = state.deletedChars + deletedCount,
                lastKeystrokeMillis = nowMillis,
                currentWordStartMillis = nowMillis,
                currentWordTypos = 0,
                currentWordBackspaces = 0,
                wordResults = state.wordResults + wordResult,
                interKeyIntervals = updatedIntervals,
                charAccums = updatedCharAccums,
            )
        }

        var addedTypos = 0
        for (i in insertedStart until insertedEnd) {
            if (i >= currentWord.length || newInput[i] != currentWord[i]) {
                addedTypos++
            }
        }

        return state.copy(
            input = newInput,
            status = TypingTestStatus.RUNNING,
            totalKeystrokes = state.totalKeystrokes + addedKeystrokes,
            typoCount = state.typoCount + addedTypos,
            startTimeMillis = startedAt,
            backspaceCount = state.backspaceCount + addedBackspaces,
            deletedChars = state.deletedChars + deletedCount,
            lastKeystrokeMillis = nowMillis,
            currentWordStartMillis = wordStartMillis,
            currentWordTypos = state.currentWordTypos + addedTypos,
            currentWordBackspaces = state.currentWordBackspaces + addedBackspaces,
            interKeyIntervals = updatedIntervals,
            charAccums = updatedCharAccums,
        )
    }

    private fun accumulateChars(
        existing: Map<Char, CharTypingResult>,
        currentWord: String,
        newInput: String,
        insertedStart: Int,
        insertedEnd: Int,
        addedKeystrokes: Int,
        deltaMillis: Long?,
    ): Map<Char, CharTypingResult> {
        if (insertedStart >= insertedEnd || insertedStart >= currentWord.length) {
            return existing
        }
        val updated = existing.toMutableMap()
        val end = minOf(insertedEnd, currentWord.length)
        for (i in insertedStart until end) {
            val expected = currentWord[i]
            val isCorrect = newInput[i] == expected
            val previous = updated[expected] ?: CharTypingResult(
                expectedChar = expected,
                attempts = 0,
                typos = 0,
                totalLatencyMillis = 0L,
                timedHits = 0,
            )
            val recordLatency = isCorrect && addedKeystrokes == 1 && deltaMillis != null
            updated[expected] = previous.copy(
                attempts = previous.attempts + 1,
                typos = previous.typos + if (isCorrect) 0 else 1,
                totalLatencyMillis = previous.totalLatencyMillis + if (recordLatency) deltaMillis else 0L,
                timedHits = previous.timedHits + if (recordLatency) 1 else 0,
            )
        }
        return updated
    }

    fun formatAccuracy(accuracyPercent: Double): String {
        val clamped = accuracyPercent.coerceIn(0.0, 100.0)
        val tenths = (clamped * 10.0).roundToInt()
        return "${tenths / 10}.${tenths % 10}%"
    }

    fun formatDurationSeconds(elapsedMillis: Long): String {
        val tenths = (elapsedMillis.coerceAtLeast(0L) / 100.0).roundToInt()
        return "${tenths / 10}.${tenths % 10}s"
    }

    fun formatOneDecimal(value: Double): String {
        val tenths = (abs(value) * 10.0).roundToInt()
        val sign = if (value < 0.0 && tenths > 0) "-" else ""
        return "$sign${tenths / 10}.${tenths % 10}"
    }

    fun formatCount(value: Long): String {
        val sign = if (value < 0L) "-" else ""
        val digits = abs(value).toString()
        if (digits.length <= 3) return "$sign$digits"
        val sb = StringBuilder(digits.length + digits.length / 3 + sign.length)
        sb.append(sign)
        val firstGroup = digits.length % 3
        if (firstGroup > 0) {
            sb.append(digits, 0, firstGroup)
            sb.append(',')
        }
        var i = firstGroup
        while (i < digits.length) {
            sb.append(digits, i, i + 3)
            if (i + 3 < digits.length) sb.append(',')
            i += 3
        }
        return sb.toString()
    }

    fun formatTotalPracticeTime(totalMillis: Long): String {
        val totalSeconds = totalMillis.coerceAtLeast(0L) / 1000L
        val hours = totalSeconds / 3600L
        val minutes = (totalSeconds % 3600L) / 60L
        val seconds = totalSeconds % 60L
        return when {
            hours > 0L -> "${hours}h ${minutes}m"
            minutes > 0L -> "${minutes}m ${seconds}s"
            else -> "${seconds}s"
        }
    }

    fun formatWordDuration(durationMillis: Long): String {
        val clamped = durationMillis.coerceAtLeast(0L)
        return if (clamped < 1000L) {
            "$clamped ms"
        } else {
            formatDurationSeconds(clamped)
        }
    }
}
