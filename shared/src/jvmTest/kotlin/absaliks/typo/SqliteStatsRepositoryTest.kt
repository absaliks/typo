package absaliks.typo

import absaliks.typo.stats.SqliteStatsRepository
import absaliks.typo.stats.StatsRange
import absaliks.typo.stats.WordRankingFilter
import absaliks.typo.stats.plainTextClipEntry
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.platform.asAwtTransferable
import kotlinx.coroutines.runBlocking
import java.awt.datatransfer.DataFlavor
import java.io.File
import java.sql.DriverManager
import kotlin.io.path.ExperimentalPathApi
import kotlin.io.path.createTempDirectory
import kotlin.io.path.deleteRecursively
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SqliteStatsRepositoryTest {

    private fun buildStats(
        line: String,
        charDurationMs: Long,
        wordDurationsMs: Map<Int, Long> = emptyMap(),
        typoOnWordIndex: Int? = null,
    ): TypingTestStats {
        var state = TypingTestEngine.createSession(line)
        var now = 0L
        state.words.forEachIndexed { wordIndex, word ->
            val targetDuration = wordDurationsMs[wordIndex] ?: (word.length * charDurationMs)
            val perChar = (targetDuration / word.length.coerceAtLeast(1)).coerceAtLeast(1L)
            var current = ""
            word.forEachIndexed { charIndex, ch ->
                if (wordIndex == typoOnWordIndex && charIndex == 0) {
                    val wrong = if (ch == 'z') 'x' else 'z'
                    state = TypingTestEngine.onInputChanged(state, "$wrong", now)
                    now += perChar
                    state = TypingTestEngine.onInputChanged(state, "", now)
                    now += perChar
                }
                current += ch
                state = TypingTestEngine.onInputChanged(state, current, now)
                now += perChar
            }
            if (wordIndex < state.words.lastIndex) {
                state = TypingTestEngine.onInputChanged(state, "$current ", now)
                now += perChar
            }
        }
        return assertNotNull(state.stats)
    }

    @OptIn(ExperimentalPathApi::class)
    @Test
    fun fileBackedPersistenceSurvivesCloseAndReopen() = runBlocking {
        val tempDir = createTempDirectory("typo-sqlite-test-")
        val dbFile = tempDir.resolve("stats.db").toFile()
        val now = 1_760_000_000_000L
        try {
            val stats = buildStats("alpha beta gamma", charDurationMs = 150L, typoOnWordIndex = 1)
            SqliteStatsRepository(dbFile.absolutePath).use { repo ->
                val insertedId = repo.recordSession(now, "alpha beta gamma", stats)
                assertTrue(insertedId > 0L)
            }

            SqliteStatsRepository(dbFile.absolutePath).use { reopened ->
                assertEquals(1, reopened.getAllTimeSessionCount())
                assertEquals(stats.charsPerMinute, reopened.getAllTimeBestCpm())

                val snapshot = reopened.loadStats(
                    range = StatsRange.ALL_TIME,
                    wordFilter = WordRankingFilter(minWordLength = 1, minOccurrences = 1),
                    nowEpochMs = now,
                )
                assertEquals(1, snapshot.summary.sessionCount)
                val record = snapshot.sessionsChronological.single()
                assertEquals("alpha beta gamma", record.sourceLine)
                assertEquals(stats.completedChars, record.completedChars)
                assertEquals(stats.wordCount, record.wordCount)
                assertEquals(stats.elapsedMillis, record.elapsedMillis)
                assertEquals(stats.charsPerMinute, record.charsPerMinute)
                assertEquals(stats.rawCharsPerMinute, record.rawCharsPerMinute)
                assertEquals(stats.burstCharsPerMinute, record.burstCharsPerMinute)
                assertEquals(stats.typoCount, record.typoCount)
                assertEquals(stats.backspaceCount, record.backspaceCount)
                assertEquals(stats.deletedChars, record.deletedChars)
                assertEquals(stats.errorWordCount, record.errorWordCount)
                assertEquals(3, snapshot.fastestWords.size)
                assertTrue(snapshot.mostMistypedChars.isNotEmpty())
                assertTrue(snapshot.slowestChars.isNotEmpty())
            }
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun wordRankingsNormalizeAggregateWeightedCpmAndApplyFilters() = runBlocking {
        val now = 1_760_000_000_000L
        SqliteStatsRepository(":memory:").use { repo ->
            val fast = WordTypingResult(
                wordIndex = 0,
                rawWord = "Valley,",
                normalizedWord = TypingTestEngine.normalizeWord("Valley,"),
                charCount = 6,
                effectiveChars = 6,
                durationMillis = 600L, // 600 CPM
                charsPerMinute = 600,
                typoCount = 0,
                backspaceCount = 0,
            )
            val valleySlow = WordTypingResult(
                wordIndex = 0,
                rawWord = "valley",
                normalizedWord = TypingTestEngine.normalizeWord("valley"),
                charCount = 6,
                effectiveChars = 6,
                durationMillis = 1_200L, // 300 CPM -> weighted avg = 12 * 60000 / 1800 = 400 CPM
                charsPerMinute = 300,
                typoCount = 1,
                backspaceCount = 1,
            )
            val shortWord = WordTypingResult(
                wordIndex = 1,
                rawWord = "to",
                normalizedWord = "to",
                charCount = 2,
                effectiveChars = 3,
                durationMillis = 180L, // 1000 CPM
                charsPerMinute = 1000,
                typoCount = 0,
                backspaceCount = 0,
            )
            val slowOnce = WordTypingResult(
                wordIndex = 2,
                rawWord = "quartz",
                normalizedWord = "quartz",
                charCount = 6,
                effectiveChars = 6,
                durationMillis = 3_000L, // 120 CPM
                charsPerMinute = 120,
                typoCount = 2,
                backspaceCount = 1,
            )
            val fastTwiceA = WordTypingResult(
                wordIndex = 3,
                rawWord = "speed",
                normalizedWord = "speed",
                charCount = 5,
                effectiveChars = 5,
                durationMillis = 500L, // 600 CPM
                charsPerMinute = 600,
                typoCount = 0,
                backspaceCount = 0,
            )
            val fastTwiceB = fastTwiceA.copy(durationMillis = 500L, charsPerMinute = 600)

            repo.recordSession(
                now - 1_000L,
                "Valley, to quartz speed",
                TypingTestStats(
                    charsPerMinute = 300,
                    accuracyPercent = 90.0,
                    typoCount = 2,
                    totalKeystrokes = 20,
                    elapsedMillis = 4_000L,
                    completedChars = 20,
                    wordCount = 4,
                    wordResults = listOf(fast, shortWord, slowOnce, fastTwiceA),
                ),
            )
            repo.recordSession(
                now,
                "valley speed",
                TypingTestStats(
                    charsPerMinute = 320,
                    accuracyPercent = 95.0,
                    typoCount = 1,
                    totalKeystrokes = 12,
                    elapsedMillis = 2_000L,
                    completedChars = 12,
                    wordCount = 2,
                    wordResults = listOf(valleySlow, fastTwiceB),
                ),
            )

            val defaultSnapshot = repo.loadStats(
                range = StatsRange.ALL_TIME,
                wordFilter = WordRankingFilter(minWordLength = 3, minOccurrences = 1),
                nowEpochMs = now,
            )
            assertEquals(listOf("speed", "valley", "quartz"), defaultSnapshot.fastestWords.map { it.word })
            assertEquals(listOf("quartz", "valley", "speed"), defaultSnapshot.slowestWords.map { it.word })
            val valleySummary = defaultSnapshot.fastestWords.first { it.word == "valley" }
            assertEquals(400, valleySummary.averageCpm)
            assertEquals(2, valleySummary.occurrences)
            assertEquals(1, valleySummary.totalTypos)

            val includeShort = repo.loadStats(
                range = StatsRange.ALL_TIME,
                wordFilter = WordRankingFilter(minWordLength = 1, minOccurrences = 1),
                nowEpochMs = now,
            )
            assertEquals("to", includeShort.fastestWords.first().word)

            val repeatedOnly = repo.loadStats(
                range = StatsRange.ALL_TIME,
                wordFilter = WordRankingFilter(minWordLength = 3, minOccurrences = 2),
                nowEpochMs = now,
            )
            assertEquals(listOf("speed", "valley"), repeatedOnly.fastestWords.map { it.word })
        }
    }

    @Test
    fun charPerformanceRanksErrorsAndSupportsSingleHitFallback() = runBlocking {
        val now = 1_760_000_000_000L
        SqliteStatsRepository(":memory:").use { repo ->
            val stats = TypingTestStats(
                charsPerMinute = 250,
                accuracyPercent = 85.0,
                typoCount = 3,
                totalKeystrokes = 20,
                elapsedMillis = 5_000L,
                completedChars = 20,
                wordCount = 4,
                charResults = listOf(
                    CharTypingResult('a', attempts = 10, typos = 0, totalLatencyMillis = 100L, timedHits = 1),
                    CharTypingResult('q', attempts = 4, typos = 2, totalLatencyMillis = 450L, timedHits = 1),
                    CharTypingResult('z', attempts = 5, typos = 1, totalLatencyMillis = 300L, timedHits = 1),
                ),
            )
            repo.recordSession(now, "aqz", stats)

            val snapshot = repo.loadStats(nowEpochMs = now)
            assertEquals(listOf('q', 'z'), snapshot.mostMistypedChars.map { it.expectedChar })
            assertEquals(50.0, snapshot.mostMistypedChars.first().errorRatePercent, absoluteTolerance = 0.01)
            // Single-session fallback when no char has timedHits >= 2
            assertEquals(listOf('q', 'z', 'a'), snapshot.slowestChars.map { it.expectedChar })
        }
    }

    @OptIn(ExperimentalPathApi::class)
    @Test
    fun timeRangesStreaksAndClearAllWorkEndToEnd() = runBlocking {
        val dayMs = 86_400_000L
        val now = 100L * dayMs
        val tempDir = createTempDirectory("typo-sqlite-clear-")
        val dbFile = tempDir.resolve("stats.db").toFile()
        try {
            SqliteStatsRepository(dbFile.absolutePath).use { repo ->
                // Insert 25 sessions across 45 days (from day 55 to day 100)
                for (i in 0 until 25) {
                    val daysAgo = when {
                        i < 5 -> 45L - i // 45..41 days ago
                        i < 12 -> 25L - (i - 5) // 25..19 days ago
                        i < 20 -> 12L - (i - 12) // 12..5 days ago
                        else -> (24 - i).toLong() // 4,3,2,1,0 days ago -> 13-day streak ending today
                    }
                    val ts = now - daysAgo * dayMs
                    val stats = buildStats("one two", charDurationMs = (220 - i * 3).toLong())
                    repo.recordSession(ts, "one two", stats)
                }

                val allTime = repo.loadStats(StatsRange.ALL_TIME, nowEpochMs = now)
                assertEquals(25, allTime.allTimeSessionCount)
                assertEquals(25, allTime.summary.sessionCount)
                assertEquals(13, allTime.summary.currentStreakDays)
                assertEquals(13, allTime.summary.longestStreakDays)
                assertNotNull(allTime.summary.recentCpmDelta)

                val last7 = repo.loadStats(StatsRange.LAST_7_DAYS, nowEpochMs = now)
                assertEquals(8, last7.summary.sessionCount) // daysAgo: 7,6,5,4,3,2,1,0
                assertEquals(25, last7.allTimeSessionCount)

                val last30 = repo.loadStats(StatsRange.LAST_30_DAYS, nowEpochMs = now)
                assertEquals(20, last30.summary.sessionCount) // i in 5..24

                val last20 = repo.loadStats(StatsRange.LAST_20_TESTS, nowEpochMs = now)
                assertEquals(20, last20.summary.sessionCount)

                repo.clearAll()
                assertEquals(0, repo.getAllTimeSessionCount())
                assertNull(repo.getAllTimeBestCpm())
                val cleared = repo.loadStats(StatsRange.ALL_TIME, nowEpochMs = now)
                assertEquals(0, cleared.summary.sessionCount)
                assertEquals(0, cleared.allTimeSessionCount)
            }

            // Confirm cascading deletion across all three tables
            DriverManager.getConnection("jdbc:sqlite:${dbFile.absolutePath}").use { conn ->
                conn.createStatement().use { stmt ->
                    for (table in listOf("sessions", "word_stats", "char_stats")) {
                        stmt.executeQuery("SELECT COUNT(*) FROM $table").use { rs ->
                            assertTrue(rs.next())
                            assertEquals(0, rs.getInt(1), "Expected $table to be empty after clearAll()")
                        }
                    }
                }
            }
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @OptIn(ExperimentalPathApi::class)
    @Test
    fun deleteSessionCascadesAndLeavesOtherSessionsIntact() = runBlocking {
        val tempDir = createTempDirectory("typo-sqlite-delete-")
        val dbFile = tempDir.resolve("stats.db").toFile()
        val now = 1_760_000_000_000L
        try {
            val firstStats = buildStats("alpha beta", charDurationMs = 200L)
            val secondStats = buildStats("quartz zebra", charDurationMs = 100L, typoOnWordIndex = 0)
            val firstId: Long
            val secondId: Long

            SqliteStatsRepository(dbFile.absolutePath).use { repo ->
                firstId = repo.recordSession(now, "alpha beta", firstStats)
                secondId = repo.recordSession(now + 1_000L, "quartz zebra", secondStats)
                assertEquals(2, repo.getAllTimeSessionCount())
                assertEquals(secondStats.charsPerMinute, repo.getAllTimeBestCpm())

                assertTrue(repo.deleteSession(secondId))
                assertFalse(repo.deleteSession(secondId))
                assertFalse(repo.deleteSession(999_999L))

                assertEquals(1, repo.getAllTimeSessionCount())
                assertEquals(firstStats.charsPerMinute, repo.getAllTimeBestCpm())

                val snapshot = repo.loadStats(
                    range = StatsRange.ALL_TIME,
                    wordFilter = WordRankingFilter(minWordLength = 1, minOccurrences = 1),
                    nowEpochMs = now + 2_000L,
                )
                assertEquals(1, snapshot.summary.sessionCount)
                assertEquals(listOf(firstId), snapshot.sessionsChronological.map { it.id })
                assertEquals(setOf("alpha", "beta"), snapshot.fastestWords.map { it.word }.toSet())
                assertTrue(snapshot.mostMistypedChars.isEmpty())
            }

            DriverManager.getConnection("jdbc:sqlite:${dbFile.absolutePath}").use { conn ->
                conn.prepareStatement("SELECT COUNT(*) FROM sessions WHERE id = ?").use { ps ->
                    ps.setLong(1, secondId)
                    ps.executeQuery().use { rs ->
                        assertTrue(rs.next())
                        assertEquals(0, rs.getInt(1), "Expected deleted session row to be gone")
                    }
                    ps.setLong(1, firstId)
                    ps.executeQuery().use { rs ->
                        assertTrue(rs.next())
                        assertEquals(1, rs.getInt(1), "Expected kept session row to remain")
                    }
                }
                for (table in listOf("word_stats", "char_stats")) {
                    conn.prepareStatement("SELECT COUNT(*) FROM $table WHERE session_id = ?").use { ps ->
                        ps.setLong(1, secondId)
                        ps.executeQuery().use { rs ->
                            assertTrue(rs.next())
                            assertEquals(0, rs.getInt(1), "Expected $table rows for deleted session to cascade")
                        }
                        ps.setLong(1, firstId)
                        ps.executeQuery().use { rs ->
                            assertTrue(rs.next())
                            assertTrue(rs.getInt(1) > 0, "Expected $table rows for kept session to remain")
                        }
                    }
                }
            }
        } finally {
            tempDir.deleteRecursively()
        }
    }

    private fun sqliteDiskSize(dbFile: File): Long {
        var total = dbFile.length()
        for (suffix in listOf("-wal", "-shm")) {
            val sidecar = File("${dbFile.path}$suffix")
            if (sidecar.isFile) {
                total += sidecar.length()
            }
        }
        return total
    }

    @OptIn(ExperimentalPathApi::class)
    @Test
    fun databaseInfoReportsNormalizedPathAndSizeAcrossWritesAndClear() = runBlocking {
        val tempDir = createTempDirectory("typo-sqlite-info-")
        val rawPath = tempDir.resolve("nested/../stats.db").toString()
        val expectedFile = tempDir.resolve("stats.db").toFile().absoluteFile.normalize()
        val now = 1_760_000_000_000L
        try {
            SqliteStatsRepository(rawPath).use { repo ->
                assertEquals(expectedFile.path, repo.databasePath)

                val initialSnapshot = repo.loadStats(nowEpochMs = now)
                val initialInfo = assertNotNull(initialSnapshot.databaseInfo)
                assertEquals(expectedFile.path, initialInfo.path)
                val initialSize = assertNotNull(initialInfo.sizeBytes)
                assertTrue(initialSize > 0L)
                assertEquals(sqliteDiskSize(expectedFile), initialSize)

                val stats = buildStats(
                    line = "alpha beta gamma delta epsilon zeta eta theta iota kappa",
                    charDurationMs = 120L,
                    typoOnWordIndex = 2,
                )
                repeat(20) { index ->
                    repo.recordSession(now + index * 1_000L, stats.wordResults.joinToString(" ") { it.rawWord }, stats)
                }

                val populatedSnapshot = repo.loadStats(nowEpochMs = now + 25_000L)
                val populatedInfo = assertNotNull(populatedSnapshot.databaseInfo)
                val populatedSize = assertNotNull(populatedInfo.sizeBytes)
                assertEquals(sqliteDiskSize(expectedFile), populatedSize)
                assertTrue(
                    populatedSize > initialSize,
                    "Expected database size to grow after inserts ($populatedSize <= $initialSize)",
                )

                repo.clearAll()
                val clearedSnapshot = repo.loadStats(nowEpochMs = now + 30_000L)
                val clearedInfo = assertNotNull(clearedSnapshot.databaseInfo)
                val clearedSize = assertNotNull(clearedInfo.sizeBytes)
                assertTrue(clearedSize > 0L)
                assertEquals(sqliteDiskSize(expectedFile), clearedSize)
            }
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun inMemorySqliteReportsMemoryPathAndLogicalSize() = runBlocking {
        SqliteStatsRepository(":memory:").use { repo ->
            assertEquals(":memory:", repo.databasePath)
            val snapshot = repo.loadStats()
            val info = assertNotNull(snapshot.databaseInfo)
            assertEquals(":memory:", info.path)
            val size = assertNotNull(info.sizeBytes)
            assertTrue(size > 0L)
        }
    }

    @OptIn(ExperimentalComposeUiApi::class)
    @Test
    fun plainTextClipEntryExposesStringFlavor() {
        val samplePath = "/tmp/typo/stats.db"
        val clipEntry = plainTextClipEntry(samplePath)
        val transferable = assertNotNull(clipEntry.asAwtTransferable)
        assertEquals(samplePath, transferable.getTransferData(DataFlavor.stringFlavor))
    }
}
