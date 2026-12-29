package absaliks.typo

import kotlin.math.roundToInt
import kotlin.random.Random

enum class TypingTestStatus {
    IDLE,
    RUNNING,
    FINISHED,
}

data class TypingTestStats(
    val charsPerMinute: Int,
    val accuracyPercent: Double,
    val typoCount: Int,
    val totalKeystrokes: Int,
    val elapsedMillis: Long,
    val completedChars: Int,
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
            val charsPerMinute = if (elapsedMillis <= 0L) {
                0
            } else {
                (completedChars * 60_000.0 / elapsedMillis).roundToInt()
            }
            val accuracyPercent = if (totalKeystrokes == 0) {
                100.0
            } else {
                ((totalKeystrokes - typoCount).coerceAtLeast(0).toDouble() / totalKeystrokes) * 100.0
            }
            return TypingTestStats(
                charsPerMinute = charsPerMinute,
                accuracyPercent = accuracyPercent,
                typoCount = typoCount,
                totalKeystrokes = totalKeystrokes,
                elapsedMillis = elapsedMillis,
                completedChars = completedChars,
            )
        }
}

object TypingTestEngine {
    private val whitespaceRegex = Regex("\\s+")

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
        val isLastWord = state.currentWordIndex == state.words.lastIndex

        if (!isLastWord && newInput == "$currentWord ") {
            return state.copy(
                currentWordIndex = state.currentWordIndex + 1,
                input = "",
                status = TypingTestStatus.RUNNING,
                totalKeystrokes = state.totalKeystrokes + addedKeystrokes,
                startTimeMillis = startedAt,
            )
        }

        if (isLastWord && (newInput == currentWord || newInput == "$currentWord ")) {
            return state.copy(
                currentWordIndex = state.words.size,
                input = "",
                status = TypingTestStatus.FINISHED,
                totalKeystrokes = state.totalKeystrokes + addedKeystrokes,
                startTimeMillis = startedAt,
                endTimeMillis = nowMillis,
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
        )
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
}
