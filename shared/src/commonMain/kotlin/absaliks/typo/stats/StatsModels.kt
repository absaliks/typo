package absaliks.typo.stats

import kotlin.math.roundToLong

enum class StatsRange(val label: String) {
    ALL_TIME("All time"),
    LAST_7_DAYS("7 days"),
    LAST_30_DAYS("30 days"),
    LAST_20_TESTS("Last 20"),
}

data class WordRankingFilter(
    val minWordLength: Int = 3,
    val minOccurrences: Int = 1,
    val limit: Int = 10,
)

data class SessionRecord(
    val id: Long,
    val completedAtEpochMs: Long,
    val sourceLine: String,
    val completedChars: Int,
    val wordCount: Int,
    val elapsedMillis: Long,
    val charsPerMinute: Int,
    val rawCharsPerMinute: Int,
    val burstCharsPerMinute: Int,
    val wordsPerMinute: Double,
    val accuracyPercent: Double,
    val consistencyPercent: Double,
    val typoCount: Int,
    val totalKeystrokes: Int,
    val backspaceCount: Int,
    val deletedChars: Int,
    val errorWordCount: Int,
    val avgInterKeyMillis: Double,
    val maxPauseMillis: Long,
)

data class WordSpeedSummary(
    val word: String,
    val averageCpm: Int,
    val bestCpm: Int,
    val worstCpm: Int,
    val averageDurationMillis: Long,
    val occurrences: Int,
    val totalTypos: Int,
    val totalBackspaces: Int,
    val cleanRatePercent: Double,
)

data class CharPerformanceSummary(
    val expectedChar: Char,
    val attempts: Int,
    val typos: Int,
    val errorRatePercent: Double,
    val averageLatencyMillis: Double,
    val timedHits: Int,
)

data class OverallStatsSummary(
    val sessionCount: Int,
    val totalCharsTyped: Long,
    val totalWordsTyped: Long,
    val totalElapsedMillis: Long,
    val totalTypos: Long,
    val totalBackspaces: Long,
    val averageCpm: Double,
    val averageRawCpm: Double,
    val averageWpm: Double,
    val bestCpm: Int,
    val bestWpm: Double,
    val bestBurstCpm: Int,
    val averageAccuracyPercent: Double,
    val averageConsistencyPercent: Double,
    val averageInterKeyMillis: Double,
    val recentCpmDelta: Double?,
    val recentAccuracyDelta: Double?,
    val currentStreakDays: Int,
    val longestStreakDays: Int,
) {
    companion object {
        val EMPTY = OverallStatsSummary(
            sessionCount = 0,
            totalCharsTyped = 0L,
            totalWordsTyped = 0L,
            totalElapsedMillis = 0L,
            totalTypos = 0L,
            totalBackspaces = 0L,
            averageCpm = 0.0,
            averageRawCpm = 0.0,
            averageWpm = 0.0,
            bestCpm = 0,
            bestWpm = 0.0,
            bestBurstCpm = 0,
            averageAccuracyPercent = 0.0,
            averageConsistencyPercent = 0.0,
            averageInterKeyMillis = 0.0,
            recentCpmDelta = null,
            recentAccuracyDelta = null,
            currentStreakDays = 0,
            longestStreakDays = 0,
        )
    }
}

data class StatsDatabaseInfo(
    val path: String,
    val sizeBytes: Long?,
)

data class StatsSnapshot(
    val summary: OverallStatsSummary,
    val sessionsChronological: List<SessionRecord>,
    val recentSessions: List<SessionRecord>,
    val fastestWords: List<WordSpeedSummary>,
    val slowestWords: List<WordSpeedSummary>,
    val mostMistypedChars: List<CharPerformanceSummary>,
    val slowestChars: List<CharPerformanceSummary>,
    val allTimeSessionCount: Int,
    val allTimeBestCpm: Int,
    val databaseInfo: StatsDatabaseInfo? = null,
)

fun formatFileSize(bytes: Long): String {
    val clamped = bytes.coerceAtLeast(0L)
    if (clamped < 1024L) return "$clamped B"
    val units = arrayOf("KB", "MB", "GB", "TB")
    var value = clamped / 1024.0
    var unitIndex = 0
    var tenths = (value * 10.0).roundToLong()
    while (unitIndex < units.lastIndex && tenths >= 10_240L) {
        value /= 1024.0
        unitIndex++
        tenths = (value * 10.0).roundToLong()
    }
    return "${tenths / 10}.${tenths % 10} ${units[unitIndex]}"
}

fun computePracticeStreaks(
    sessionEpochMillis: List<Long>,
    nowEpochMs: Long,
    toEpochDay: (Long) -> Long = ::epochDayLocal,
): Pair<Int, Int> {
    if (sessionEpochMillis.isEmpty()) return 0 to 0
    val days = sessionEpochMillis.map(toEpochDay).distinct().sorted()
    var longest = 1
    var run = 1
    for (i in 1 until days.size) {
        if (days[i] == days[i - 1] + 1L) {
            run++
            if (run > longest) longest = run
        } else {
            run = 1
        }
    }

    val today = toEpochDay(nowEpochMs)
    val latestDay = days.last()
    val current = if (latestDay == today || latestDay == today - 1L) {
        var streak = 1
        for (i in days.lastIndex - 1 downTo 0) {
            if (days[i] == days[i + 1] - 1L) {
                streak++
            } else {
                break
            }
        }
        streak
    } else {
        0
    }
    return current to longest
}

fun computeProgressionDeltas(
    sessionsChronological: List<SessionRecord>,
): Pair<Double?, Double?> {
    if (sessionsChronological.size < 4) return null to null
    val window = minOf(5, sessionsChronological.size / 2)
    val early = sessionsChronological.take(window)
    val recent = sessionsChronological.takeLast(window)
    val cpmDelta = recent.map { it.charsPerMinute }.average() - early.map { it.charsPerMinute }.average()
    val accuracyDelta = recent.map { it.accuracyPercent }.average() - early.map { it.accuracyPercent }.average()
    return cpmDelta to accuracyDelta
}
