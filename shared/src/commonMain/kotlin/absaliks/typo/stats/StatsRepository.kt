package absaliks.typo.stats

import absaliks.typo.CharTypingResult
import absaliks.typo.TypingTestEngine
import absaliks.typo.TypingTestStats
import absaliks.typo.WordTypingResult
import kotlin.math.roundToLong

interface StatsRepository {
    val databasePath: String?
        get() = null

    suspend fun recordSession(
        completedAtEpochMs: Long,
        sourceLine: String,
        stats: TypingTestStats,
    ): Long

    suspend fun loadStats(
        range: StatsRange = StatsRange.ALL_TIME,
        wordFilter: WordRankingFilter = WordRankingFilter(),
        nowEpochMs: Long = currentEpochMillis(),
    ): StatsSnapshot

    suspend fun getAllTimeBestCpm(): Int?

    suspend fun getAllTimeSessionCount(): Int

    suspend fun deleteSession(sessionId: Long): Boolean

    suspend fun clearAll()
}

class InMemoryStatsRepository : StatsRepository {
    private data class StoredSession(
        val record: SessionRecord,
        val words: List<WordTypingResult>,
        val chars: List<CharTypingResult>,
    )

    private var nextId = 1L
    private val storedSessions = mutableListOf<StoredSession>()

    override suspend fun recordSession(
        completedAtEpochMs: Long,
        sourceLine: String,
        stats: TypingTestStats,
    ): Long {
        val id = nextId++
        val record = SessionRecord(
            id = id,
            completedAtEpochMs = completedAtEpochMs,
            sourceLine = sourceLine,
            completedChars = stats.completedChars,
            wordCount = stats.wordCount,
            elapsedMillis = stats.elapsedMillis,
            charsPerMinute = stats.charsPerMinute,
            rawCharsPerMinute = stats.rawCharsPerMinute,
            burstCharsPerMinute = stats.burstCharsPerMinute,
            wordsPerMinute = stats.wordsPerMinute,
            accuracyPercent = stats.accuracyPercent,
            consistencyPercent = stats.consistencyPercent,
            typoCount = stats.typoCount,
            totalKeystrokes = stats.totalKeystrokes,
            backspaceCount = stats.backspaceCount,
            deletedChars = stats.deletedChars,
            errorWordCount = stats.errorWordCount,
            avgInterKeyMillis = stats.avgInterKeyMillis,
            maxPauseMillis = stats.maxPauseMillis,
        )
        storedSessions.add(
            StoredSession(
                record = record,
                words = stats.wordResults,
                chars = stats.charResults,
            ),
        )
        return id
    }

    override suspend fun loadStats(
        range: StatsRange,
        wordFilter: WordRankingFilter,
        nowEpochMs: Long,
    ): StatsSnapshot {
        val allSorted = storedSessions.sortedWith(
            compareBy<StoredSession> { it.record.completedAtEpochMs }.thenBy { it.record.id },
        )
        val filtered = when (range) {
            StatsRange.ALL_TIME -> allSorted
            StatsRange.LAST_7_DAYS -> {
                val cutoff = nowEpochMs - 7L * 86_400_000L
                allSorted.filter { it.record.completedAtEpochMs >= cutoff }
            }

            StatsRange.LAST_30_DAYS -> {
                val cutoff = nowEpochMs - 30L * 86_400_000L
                allSorted.filter { it.record.completedAtEpochMs >= cutoff }
            }

            StatsRange.LAST_20_TESTS -> allSorted.takeLast(20)
        }

        val allTimeCount = allSorted.size
        val allTimeBestCpm = allSorted.maxOfOrNull { it.record.charsPerMinute } ?: 0
        val [currentStreak, longestStreak] = computePracticeStreaks(
            sessionEpochMillis = allSorted.map { it.record.completedAtEpochMs },
            nowEpochMs = nowEpochMs,
        )

        val recordsChrono = filtered.map { it.record }
        val [cpmDelta, accDelta] = computeProgressionDeltas(recordsChrono)
        val summary = if (recordsChrono.isEmpty()) {
            OverallStatsSummary.EMPTY.copy(
                currentStreakDays = currentStreak,
                longestStreakDays = longestStreak,
            )
        } else {
            OverallStatsSummary(
                sessionCount = recordsChrono.size,
                totalCharsTyped = recordsChrono.sumOf { it.completedChars.toLong() },
                totalWordsTyped = recordsChrono.sumOf { it.wordCount.toLong() },
                totalElapsedMillis = recordsChrono.sumOf { it.elapsedMillis },
                totalTypos = recordsChrono.sumOf { it.typoCount.toLong() },
                totalBackspaces = recordsChrono.sumOf { it.backspaceCount.toLong() },
                averageCpm = recordsChrono.map { it.charsPerMinute }.average(),
                averageRawCpm = recordsChrono.map { it.rawCharsPerMinute }.average(),
                averageWpm = recordsChrono.map { it.wordsPerMinute }.average(),
                bestCpm = recordsChrono.maxOf { it.charsPerMinute },
                bestWpm = recordsChrono.maxOf { it.wordsPerMinute },
                bestBurstCpm = recordsChrono.maxOf { it.burstCharsPerMinute },
                averageAccuracyPercent = recordsChrono.map { it.accuracyPercent }.average(),
                averageConsistencyPercent = recordsChrono.map { it.consistencyPercent }.average(),
                averageInterKeyMillis = recordsChrono.map { it.avgInterKeyMillis }.average(),
                recentCpmDelta = cpmDelta,
                recentAccuracyDelta = accDelta,
                currentStreakDays = currentStreak,
                longestStreakDays = longestStreak,
            )
        }

        val wordSummaries = filtered
            .flatMap { it.words }
            .filter {
                it.durationMillis > 0L &&
                    it.effectiveChars > 0 &&
                    it.normalizedWord.length >= wordFilter.minWordLength
            }
            .groupBy { it.normalizedWord }
            .mapNotNull { [word, entries] ->
                if (entries.size < wordFilter.minOccurrences) return@mapNotNull null
                val totalEffectiveChars = entries.sumOf { it.effectiveChars }
                val totalDurationMs = entries.sumOf { it.durationMillis }
                val cleanCount = entries.count { it.typoCount == 0 }
                WordSpeedSummary(
                    word = word,
                    averageCpm = TypingTestEngine.computeCpm(totalEffectiveChars, totalDurationMs),
                    bestCpm = entries.maxOf { it.charsPerMinute },
                    worstCpm = entries.minOf { it.charsPerMinute },
                    averageDurationMillis = (totalDurationMs.toDouble() / entries.size).roundToLong(),
                    occurrences = entries.size,
                    totalTypos = entries.sumOf { it.typoCount },
                    totalBackspaces = entries.sumOf { it.backspaceCount },
                    cleanRatePercent = cleanCount * 100.0 / entries.size,
                )
            }

        val fastestWords = wordSummaries
            .sortedWith(
                compareByDescending<WordSpeedSummary> { it.averageCpm }
                    .thenByDescending { it.occurrences }
                    .thenBy { it.word },
            )
            .take(wordFilter.limit)

        val slowestWords = wordSummaries
            .sortedWith(
                compareBy<WordSpeedSummary> { it.averageCpm }
                    .thenByDescending { it.totalTypos }
                    .thenByDescending { it.occurrences }
                    .thenBy { it.word },
            )
            .take(wordFilter.limit)

        val charSummaries = filtered
            .flatMap { it.chars }
            .groupBy { it.expectedChar }
            .map { [expectedChar, entries] ->
                val attempts = entries.sumOf { it.attempts }
                val typos = entries.sumOf { it.typos }
                val timedHits = entries.sumOf { it.timedHits }
                val totalLatency = entries.sumOf { it.totalLatencyMillis }
                CharPerformanceSummary(
                    expectedChar = expectedChar,
                    attempts = attempts,
                    typos = typos,
                    errorRatePercent = if (attempts == 0) 0.0 else typos * 100.0 / attempts,
                    averageLatencyMillis = if (timedHits == 0) 0.0 else totalLatency.toDouble() / timedHits,
                    timedHits = timedHits,
                )
            }

        val mostMistypedChars = charSummaries
            .filter { it.typos > 0 && it.attempts > 0 }
            .sortedWith(
                compareByDescending<CharPerformanceSummary> { it.errorRatePercent }
                    .thenByDescending { it.typos }
                    .thenBy { it.expectedChar },
            )
            .take(10)

        val slowestAtLeast2 = charSummaries
            .filter { it.timedHits >= 2 }
            .sortedWith(
                compareByDescending<CharPerformanceSummary> { it.averageLatencyMillis }
                    .thenByDescending { it.timedHits }
                    .thenBy { it.expectedChar },
            )
            .take(10)

        val slowestChars = slowestAtLeast2.ifEmpty {
            charSummaries
                .filter { it.timedHits >= 1 }
                .sortedWith(
                    compareByDescending<CharPerformanceSummary> { it.averageLatencyMillis }
                        .thenByDescending { it.timedHits }
                        .thenBy { it.expectedChar },
                )
                .take(10)
        }

        return StatsSnapshot(
            summary = summary,
            sessionsChronological = recordsChrono,
            recentSessions = recordsChrono.asReversed().take(50),
            fastestWords = fastestWords,
            slowestWords = slowestWords,
            mostMistypedChars = mostMistypedChars,
            slowestChars = slowestChars,
            allTimeSessionCount = allTimeCount,
            allTimeBestCpm = allTimeBestCpm,
        )
    }

    override suspend fun getAllTimeBestCpm(): Int? =
        storedSessions.maxOfOrNull { it.record.charsPerMinute }

    override suspend fun getAllTimeSessionCount(): Int =
        storedSessions.size

    override suspend fun deleteSession(sessionId: Long): Boolean =
        storedSessions.removeAll { it.record.id == sessionId }

    override suspend fun clearAll() {
        storedSessions.clear()
    }
}
