package absaliks.typo.stats

import absaliks.typo.TypingTestStats
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.sql.Connection
import java.sql.DriverManager
import java.sql.PreparedStatement
import java.sql.SQLException

class SqliteStatsRepository(
    private val dbPath: String = defaultStatsDbPath(),
) : StatsRepository, AutoCloseable {

    private val lock = Any()
    private val resolvedDbFile: File? = if (dbPath == ":memory:") {
        null
    } else {
        File(dbPath).absoluteFile.normalize()
    }
    override val databasePath: String = resolvedDbFile?.path ?: dbPath
    private val connection: Connection

    init {
        resolvedDbFile?.parentFile?.mkdirs()
        val jdbcUrl = if (resolvedDbFile == null) {
            "jdbc:sqlite::memory:"
        } else {
            "jdbc:sqlite:${resolvedDbFile.path}"
        }
        connection = DriverManager.getConnection(jdbcUrl)
        initializeSchema()
    }

    private fun initializeSchema() {
        connection.createStatement().use { stmt ->
            stmt.execute("PRAGMA foreign_keys = ON;")
            stmt.execute("PRAGMA busy_timeout = 5000;")
            if (resolvedDbFile != null) {
                stmt.execute("PRAGMA journal_mode = WAL;")
            }

            stmt.execute(
                """
                CREATE TABLE IF NOT EXISTS sessions (
                    id INTEGER PRIMARY KEY AUTOINCREMENT,
                    completed_at_epoch_ms INTEGER NOT NULL,
                    source_line TEXT NOT NULL,
                    completed_chars INTEGER NOT NULL,
                    word_count INTEGER NOT NULL,
                    elapsed_ms INTEGER NOT NULL,
                    chars_per_minute INTEGER NOT NULL,
                    raw_chars_per_minute INTEGER NOT NULL,
                    burst_chars_per_minute INTEGER NOT NULL,
                    words_per_minute REAL NOT NULL,
                    accuracy_percent REAL NOT NULL,
                    consistency_percent REAL NOT NULL,
                    typo_count INTEGER NOT NULL,
                    total_keystrokes INTEGER NOT NULL,
                    backspace_count INTEGER NOT NULL,
                    deleted_chars INTEGER NOT NULL,
                    error_word_count INTEGER NOT NULL,
                    avg_inter_key_ms REAL NOT NULL,
                    max_pause_ms INTEGER NOT NULL
                )
                """.trimIndent(),
            )

            stmt.execute(
                """
                CREATE TABLE IF NOT EXISTS word_stats (
                    id INTEGER PRIMARY KEY AUTOINCREMENT,
                    session_id INTEGER NOT NULL REFERENCES sessions(id) ON DELETE CASCADE,
                    word_index INTEGER NOT NULL,
                    raw_word TEXT NOT NULL,
                    normalized_word TEXT NOT NULL,
                    char_count INTEGER NOT NULL,
                    effective_chars INTEGER NOT NULL,
                    duration_ms INTEGER NOT NULL,
                    chars_per_minute INTEGER NOT NULL,
                    typo_count INTEGER NOT NULL,
                    backspace_count INTEGER NOT NULL
                )
                """.trimIndent(),
            )

            stmt.execute(
                """
                CREATE TABLE IF NOT EXISTS char_stats (
                    id INTEGER PRIMARY KEY AUTOINCREMENT,
                    session_id INTEGER NOT NULL REFERENCES sessions(id) ON DELETE CASCADE,
                    expected_char TEXT NOT NULL,
                    attempts INTEGER NOT NULL,
                    typos INTEGER NOT NULL,
                    total_latency_ms INTEGER NOT NULL,
                    timed_hits INTEGER NOT NULL
                )
                """.trimIndent(),
            )

            stmt.execute("CREATE INDEX IF NOT EXISTS idx_sessions_completed_at ON sessions(completed_at_epoch_ms DESC)")
            stmt.execute("CREATE INDEX IF NOT EXISTS idx_word_stats_session_id ON word_stats(session_id)")
            stmt.execute("CREATE INDEX IF NOT EXISTS idx_word_stats_normalized_word ON word_stats(normalized_word)")
            stmt.execute("CREATE INDEX IF NOT EXISTS idx_char_stats_session_id ON char_stats(session_id)")
            stmt.execute("CREATE INDEX IF NOT EXISTS idx_char_stats_expected_char ON char_stats(expected_char)")

            val currentVersion = stmt.executeQuery("PRAGMA user_version;").use { rs ->
                if (rs.next()) rs.getInt(1) else 0
            }
            if (currentVersion == 0) {
                stmt.execute("PRAGMA user_version = 1;")
            }
        }
    }

    override suspend fun recordSession(
        completedAtEpochMs: Long,
        sourceLine: String,
        stats: TypingTestStats,
    ): Long = withContext(Dispatchers.IO) {
        synchronized(lock) {
            val previousAutoCommit = connection.autoCommit
            connection.autoCommit = false
            try {
                val sessionId = connection.prepareStatement(
                    """
                    INSERT INTO sessions (
                        completed_at_epoch_ms,
                        source_line,
                        completed_chars,
                        word_count,
                        elapsed_ms,
                        chars_per_minute,
                        raw_chars_per_minute,
                        burst_chars_per_minute,
                        words_per_minute,
                        accuracy_percent,
                        consistency_percent,
                        typo_count,
                        total_keystrokes,
                        backspace_count,
                        deleted_chars,
                        error_word_count,
                        avg_inter_key_ms,
                        max_pause_ms
                    ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                    """.trimIndent(),
                ).use { ps ->
                    ps.setLong(1, completedAtEpochMs)
                    ps.setString(2, sourceLine)
                    ps.setInt(3, stats.completedChars)
                    ps.setInt(4, stats.wordCount)
                    ps.setLong(5, stats.elapsedMillis)
                    ps.setInt(6, stats.charsPerMinute)
                    ps.setInt(7, stats.rawCharsPerMinute)
                    ps.setInt(8, stats.burstCharsPerMinute)
                    ps.setDouble(9, stats.wordsPerMinute)
                    ps.setDouble(10, stats.accuracyPercent)
                    ps.setDouble(11, stats.consistencyPercent)
                    ps.setInt(12, stats.typoCount)
                    ps.setInt(13, stats.totalKeystrokes)
                    ps.setInt(14, stats.backspaceCount)
                    ps.setInt(15, stats.deletedChars)
                    ps.setInt(16, stats.errorWordCount)
                    ps.setDouble(17, stats.avgInterKeyMillis)
                    ps.setLong(18, stats.maxPauseMillis)
                    ps.executeUpdate()

                    connection.createStatement().use { idStmt ->
                        idStmt.executeQuery("SELECT last_insert_rowid()").use { rs ->
                            check(rs.next()) { "Failed to retrieve inserted session id" }
                            rs.getLong(1)
                        }
                    }
                }

                if (stats.wordResults.isNotEmpty()) {
                    connection.prepareStatement(
                        """
                        INSERT INTO word_stats (
                            session_id,
                            word_index,
                            raw_word,
                            normalized_word,
                            char_count,
                            effective_chars,
                            duration_ms,
                            chars_per_minute,
                            typo_count,
                            backspace_count
                        ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                        """.trimIndent(),
                    ).use { ps ->
                        for (word in stats.wordResults) {
                            ps.setLong(1, sessionId)
                            ps.setInt(2, word.wordIndex)
                            ps.setString(3, word.rawWord)
                            ps.setString(4, word.normalizedWord)
                            ps.setInt(5, word.charCount)
                            ps.setInt(6, word.effectiveChars)
                            ps.setLong(7, word.durationMillis)
                            ps.setInt(8, word.charsPerMinute)
                            ps.setInt(9, word.typoCount)
                            ps.setInt(10, word.backspaceCount)
                            ps.addBatch()
                        }
                        ps.executeBatch()
                    }
                }

                if (stats.charResults.isNotEmpty()) {
                    connection.prepareStatement(
                        """
                        INSERT INTO char_stats (
                            session_id,
                            expected_char,
                            attempts,
                            typos,
                            total_latency_ms,
                            timed_hits
                        ) VALUES (?, ?, ?, ?, ?, ?)
                        """.trimIndent(),
                    ).use { ps ->
                        for (ch in stats.charResults) {
                            ps.setLong(1, sessionId)
                            ps.setString(2, ch.expectedChar.toString())
                            ps.setInt(3, ch.attempts)
                            ps.setInt(4, ch.typos)
                            ps.setLong(5, ch.totalLatencyMillis)
                            ps.setInt(6, ch.timedHits)
                            ps.addBatch()
                        }
                        ps.executeBatch()
                    }
                }

                connection.commit()
                sessionId
            } catch (error: Throwable) {
                try {
                    connection.rollback()
                } catch (_: Throwable) {
                }
                throw error
            } finally {
                connection.autoCommit = previousAutoCommit
            }
        }
    }

    override suspend fun loadStats(
        range: StatsRange,
        wordFilter: WordRankingFilter,
        nowEpochMs: Long,
    ): StatsSnapshot = withContext(Dispatchers.IO) {
        synchronized(lock) {
            val [allTimeCount, allTimeBestCpm] = queryAllTimeMeta()
            val allTimestamps = queryAllTimestamps()
            val [currentStreak, longestStreak] = computePracticeStreaks(allTimestamps, nowEpochMs)

            val [cteSql, rangeCutoff] = when (range) {
                StatsRange.ALL_TIME -> "WITH filtered_sessions AS (SELECT * FROM sessions)" to null
                StatsRange.LAST_7_DAYS -> {
                    "WITH filtered_sessions AS (SELECT * FROM sessions WHERE completed_at_epoch_ms >= ?)" to
                        (nowEpochMs - 7L * 86_400_000L)
                }

                StatsRange.LAST_30_DAYS -> {
                    "WITH filtered_sessions AS (SELECT * FROM sessions WHERE completed_at_epoch_ms >= ?)" to
                        (nowEpochMs - 30L * 86_400_000L)
                }

                StatsRange.LAST_20_TESTS -> {
                    "WITH filtered_sessions AS (SELECT * FROM sessions ORDER BY completed_at_epoch_ms DESC, id DESC LIMIT 20)" to
                        null
                }
            }

            val sessionsChrono = queryFilteredSessions(cteSql, rangeCutoff)
            val [cpmDelta, accDelta] = computeProgressionDeltas(sessionsChrono)
            val summary = querySummary(
                cteSql = cteSql,
                rangeCutoff = rangeCutoff,
                cpmDelta = cpmDelta,
                accDelta = accDelta,
                currentStreak = currentStreak,
                longestStreak = longestStreak,
            )

            val fastestWords = queryWordRankings(
                cteSql = cteSql,
                rangeCutoff = rangeCutoff,
                wordFilter = wordFilter,
                fastest = true,
            )
            val slowestWords = queryWordRankings(
                cteSql = cteSql,
                rangeCutoff = rangeCutoff,
                wordFilter = wordFilter,
                fastest = false,
            )
            val mostMistypedChars = queryMostMistypedChars(cteSql, rangeCutoff)
            val slowestChars = querySlowestChars(cteSql, rangeCutoff, minTimedHits = 2)
                .ifEmpty { querySlowestChars(cteSql, rangeCutoff, minTimedHits = 1) }

            StatsSnapshot(
                summary = summary,
                sessionsChronological = sessionsChrono,
                recentSessions = sessionsChrono.asReversed().take(50),
                fastestWords = fastestWords,
                slowestWords = slowestWords,
                mostMistypedChars = mostMistypedChars,
                slowestChars = slowestChars,
                allTimeSessionCount = allTimeCount,
                allTimeBestCpm = allTimeBestCpm,
                databaseInfo = StatsDatabaseInfo(
                    path = databasePath,
                    sizeBytes = queryDatabaseSizeBytes(),
                ),
            )
        }
    }

    override suspend fun getAllTimeBestCpm(): Int? = withContext(Dispatchers.IO) {
        synchronized(lock) {
            val [count, best] = queryAllTimeMeta()
            if (count == 0) null else best
        }
    }

    override suspend fun getAllTimeSessionCount(): Int = withContext(Dispatchers.IO) {
        synchronized(lock) {
            queryAllTimeMeta().first
        }
    }

    override suspend fun deleteSession(sessionId: Long): Boolean = withContext(Dispatchers.IO) {
        synchronized(lock) {
            connection.prepareStatement("DELETE FROM sessions WHERE id = ?").use { ps ->
                ps.setLong(1, sessionId)
                ps.executeUpdate() > 0
            }
        }
    }

    @Suppress("SqlWithoutWhere")
    override suspend fun clearAll() = withContext(Dispatchers.IO) {
        synchronized(lock) {
            val previousAutoCommit = connection.autoCommit
            var committed = false
            connection.autoCommit = false
            try {
                connection.createStatement().use { stmt ->
                    stmt.executeUpdate("DELETE FROM char_stats")
                    stmt.executeUpdate("DELETE FROM word_stats")
                    stmt.executeUpdate("DELETE FROM sessions")
                }
                connection.commit()
                committed = true
            } catch (error: Throwable) {
                try {
                    connection.rollback()
                } catch (_: Throwable) {
                }
                throw error
            } finally {
                connection.autoCommit = previousAutoCommit
            }
            if (committed && connection.autoCommit) {
                try {
                    connection.createStatement().use { stmt ->
                        stmt.execute("VACUUM;")
                        if (resolvedDbFile != null) {
                            stmt.execute("PRAGMA wal_checkpoint(TRUNCATE);")
                        }
                    }
                } catch (_: SQLException) {
                }
            }
        }
    }

    override fun close() {
        synchronized(lock) {
            if (!connection.isClosed) {
                connection.close()
            }
        }
    }

    private fun queryDatabaseSizeBytes(): Long? {
        val mainFile = resolvedDbFile ?: return queryLogicalDatabaseSizeBytes()
        return try {
            if (!mainFile.isFile) return null
            var total = mainFile.length()
            for (suffix in listOf("-wal", "-shm")) {
                val sidecar = File("${mainFile.path}$suffix")
                if (sidecar.isFile) {
                    total += sidecar.length()
                }
            }
            total
        } catch (_: SecurityException) {
            null
        }
    }

    private fun queryLogicalDatabaseSizeBytes(): Long? {
        connection.createStatement().use { stmt ->
            val pageCount = stmt.executeQuery("PRAGMA page_count;").use { rs ->
                if (rs.next()) rs.getLong(1) else return null
            }
            val pageSize = stmt.executeQuery("PRAGMA page_size;").use { rs ->
                if (rs.next()) rs.getLong(1) else return null
            }
            return (pageCount * pageSize).coerceAtLeast(0L)
        }
    }

    private fun queryAllTimeMeta(): Pair<Int, Int> {
        connection.createStatement().use { stmt ->
            stmt.executeQuery("SELECT COUNT(*), COALESCE(MAX(chars_per_minute), 0) FROM sessions").use { rs ->
                return if (rs.next()) {
                    rs.getInt(1) to rs.getInt(2)
                } else {
                    0 to 0
                }
            }
        }
    }

    private fun queryAllTimestamps(): List<Long> {
        val timestamps = mutableListOf<Long>()
        connection.createStatement().use { stmt ->
            stmt.executeQuery("SELECT completed_at_epoch_ms FROM sessions ORDER BY completed_at_epoch_ms").use { rs ->
                while (rs.next()) {
                    timestamps.add(rs.getLong(1))
                }
            }
        }
        return timestamps
    }

    private fun bindRangeCutoff(ps: PreparedStatement, rangeCutoff: Long?): Int {
        if (rangeCutoff != null) {
            ps.setLong(1, rangeCutoff)
            return 2
        }
        return 1
    }

    private fun queryFilteredSessions(cteSql: String, rangeCutoff: Long?): List<SessionRecord> {
        val sql = """
            $cteSql
            SELECT
                id,
                completed_at_epoch_ms,
                source_line,
                completed_chars,
                word_count,
                elapsed_ms,
                chars_per_minute,
                raw_chars_per_minute,
                burst_chars_per_minute,
                words_per_minute,
                accuracy_percent,
                consistency_percent,
                typo_count,
                total_keystrokes,
                backspace_count,
                deleted_chars,
                error_word_count,
                avg_inter_key_ms,
                max_pause_ms
            FROM filtered_sessions
            ORDER BY completed_at_epoch_ms, id
        """.trimIndent()

        val sessions = mutableListOf<SessionRecord>()
        connection.prepareStatement(sql).use { ps ->
            bindRangeCutoff(ps, rangeCutoff)
            ps.executeQuery().use { rs ->
                while (rs.next()) {
                    sessions.add(
                        SessionRecord(
                            id = rs.getLong("id"),
                            completedAtEpochMs = rs.getLong("completed_at_epoch_ms"),
                            sourceLine = rs.getString("source_line"),
                            completedChars = rs.getInt("completed_chars"),
                            wordCount = rs.getInt("word_count"),
                            elapsedMillis = rs.getLong("elapsed_ms"),
                            charsPerMinute = rs.getInt("chars_per_minute"),
                            rawCharsPerMinute = rs.getInt("raw_chars_per_minute"),
                            burstCharsPerMinute = rs.getInt("burst_chars_per_minute"),
                            wordsPerMinute = rs.getDouble("words_per_minute"),
                            accuracyPercent = rs.getDouble("accuracy_percent"),
                            consistencyPercent = rs.getDouble("consistency_percent"),
                            typoCount = rs.getInt("typo_count"),
                            totalKeystrokes = rs.getInt("total_keystrokes"),
                            backspaceCount = rs.getInt("backspace_count"),
                            deletedChars = rs.getInt("deleted_chars"),
                            errorWordCount = rs.getInt("error_word_count"),
                            avgInterKeyMillis = rs.getDouble("avg_inter_key_ms"),
                            maxPauseMillis = rs.getLong("max_pause_ms"),
                        ),
                    )
                }
            }
        }
        return sessions
    }

    private fun querySummary(
        cteSql: String,
        rangeCutoff: Long?,
        cpmDelta: Double?,
        accDelta: Double?,
        currentStreak: Int,
        longestStreak: Int,
    ): OverallStatsSummary {
        val sql = """
            $cteSql
            SELECT
                COUNT(*) AS session_count,
                COALESCE(SUM(completed_chars), 0) AS total_chars,
                COALESCE(SUM(word_count), 0) AS total_words,
                COALESCE(SUM(elapsed_ms), 0) AS total_elapsed_ms,
                COALESCE(SUM(typo_count), 0) AS total_typos,
                COALESCE(SUM(backspace_count), 0) AS total_backspaces,
                COALESCE(AVG(chars_per_minute), 0.0) AS avg_cpm,
                COALESCE(AVG(raw_chars_per_minute), 0.0) AS avg_raw_cpm,
                COALESCE(AVG(words_per_minute), 0.0) AS avg_wpm,
                COALESCE(MAX(chars_per_minute), 0) AS best_cpm,
                COALESCE(MAX(words_per_minute), 0.0) AS best_wpm,
                COALESCE(MAX(burst_chars_per_minute), 0) AS best_burst_cpm,
                COALESCE(AVG(accuracy_percent), 0.0) AS avg_accuracy,
                COALESCE(AVG(consistency_percent), 0.0) AS avg_consistency,
                COALESCE(AVG(avg_inter_key_ms), 0.0) AS avg_iki
            FROM filtered_sessions
        """.trimIndent()

        connection.prepareStatement(sql).use { ps ->
            bindRangeCutoff(ps, rangeCutoff)
            ps.executeQuery().use { rs ->
                if (!rs.next() || rs.getInt("session_count") == 0) {
                    return OverallStatsSummary.EMPTY.copy(
                        currentStreakDays = currentStreak,
                        longestStreakDays = longestStreak,
                    )
                }
                return OverallStatsSummary(
                    sessionCount = rs.getInt("session_count"),
                    totalCharsTyped = rs.getLong("total_chars"),
                    totalWordsTyped = rs.getLong("total_words"),
                    totalElapsedMillis = rs.getLong("total_elapsed_ms"),
                    totalTypos = rs.getLong("total_typos"),
                    totalBackspaces = rs.getLong("total_backspaces"),
                    averageCpm = rs.getDouble("avg_cpm"),
                    averageRawCpm = rs.getDouble("avg_raw_cpm"),
                    averageWpm = rs.getDouble("avg_wpm"),
                    bestCpm = rs.getInt("best_cpm"),
                    bestWpm = rs.getDouble("best_wpm"),
                    bestBurstCpm = rs.getInt("best_burst_cpm"),
                    averageAccuracyPercent = rs.getDouble("avg_accuracy"),
                    averageConsistencyPercent = rs.getDouble("avg_consistency"),
                    averageInterKeyMillis = rs.getDouble("avg_iki"),
                    recentCpmDelta = cpmDelta,
                    recentAccuracyDelta = accDelta,
                    currentStreakDays = currentStreak,
                    longestStreakDays = longestStreak,
                )
            }
        }
    }

    private fun queryWordRankings(
        cteSql: String,
        rangeCutoff: Long?,
        wordFilter: WordRankingFilter,
        fastest: Boolean,
    ): List<WordSpeedSummary> {
        val orderBy = if (fastest) {
            "avg_cpm DESC, occurrences DESC, w.normalized_word ASC"
        } else {
            "avg_cpm ASC, total_typos DESC, occurrences DESC, w.normalized_word ASC"
        }
        val sql = """
            $cteSql
            SELECT
                w.normalized_word AS word,
                CAST(ROUND(SUM(w.effective_chars) * 60000.0 / SUM(w.duration_ms)) AS INTEGER) AS avg_cpm,
                MAX(w.chars_per_minute) AS best_cpm,
                MIN(w.chars_per_minute) AS worst_cpm,
                CAST(ROUND(AVG(w.duration_ms)) AS INTEGER) AS avg_duration_ms,
                COUNT(*) AS occurrences,
                SUM(w.typo_count) AS total_typos,
                SUM(w.backspace_count) AS total_backspaces,
                SUM(CASE WHEN w.typo_count = 0 THEN 1 ELSE 0 END) * 100.0 / COUNT(*) AS clean_rate_percent
            FROM word_stats w
            JOIN filtered_sessions fs ON fs.id = w.session_id
            WHERE w.duration_ms > 0
              AND w.effective_chars > 0
              AND LENGTH(w.normalized_word) >= ?
            GROUP BY w.normalized_word
            HAVING COUNT(*) >= ?
            ORDER BY $orderBy
            LIMIT ?
        """.trimIndent()

        val results = mutableListOf<WordSpeedSummary>()
        connection.prepareStatement(sql).use { ps ->
            var idx = bindRangeCutoff(ps, rangeCutoff)
            ps.setInt(idx++, wordFilter.minWordLength)
            ps.setInt(idx++, wordFilter.minOccurrences)
            ps.setInt(idx, wordFilter.limit)
            ps.executeQuery().use { rs ->
                while (rs.next()) {
                    results.add(
                        WordSpeedSummary(
                            word = rs.getString("word"),
                            averageCpm = rs.getInt("avg_cpm"),
                            bestCpm = rs.getInt("best_cpm"),
                            worstCpm = rs.getInt("worst_cpm"),
                            averageDurationMillis = rs.getLong("avg_duration_ms"),
                            occurrences = rs.getInt("occurrences"),
                            totalTypos = rs.getInt("total_typos"),
                            totalBackspaces = rs.getInt("total_backspaces"),
                            cleanRatePercent = rs.getDouble("clean_rate_percent"),
                        ),
                    )
                }
            }
        }
        return results
    }

    private fun queryMostMistypedChars(
        cteSql: String,
        rangeCutoff: Long?,
    ): List<CharPerformanceSummary> {
        val sql = """
            $cteSql
            SELECT
                c.expected_char AS expected_char,
                SUM(c.attempts) AS attempts,
                SUM(c.typos) AS typos,
                SUM(c.typos) * 100.0 / SUM(c.attempts) AS error_rate_percent,
                CASE WHEN SUM(c.timed_hits) > 0 THEN SUM(c.total_latency_ms) * 1.0 / SUM(c.timed_hits) ELSE 0.0 END AS avg_latency_ms,
                SUM(c.timed_hits) AS timed_hits
            FROM char_stats c
            JOIN filtered_sessions fs ON fs.id = c.session_id
            GROUP BY c.expected_char
            HAVING SUM(c.typos) > 0 AND SUM(c.attempts) > 0
            ORDER BY (SUM(c.typos) * 1.0 / SUM(c.attempts)) DESC, SUM(c.typos) DESC, c.expected_char
            LIMIT 10
        """.trimIndent()

        val results = mutableListOf<CharPerformanceSummary>()
        connection.prepareStatement(sql).use { ps ->
            bindRangeCutoff(ps, rangeCutoff)
            ps.executeQuery().use { rs ->
                while (rs.next()) {
                    val ch = rs.getString("expected_char").firstOrNull() ?: continue
                    results.add(
                        CharPerformanceSummary(
                            expectedChar = ch,
                            attempts = rs.getInt("attempts"),
                            typos = rs.getInt("typos"),
                            errorRatePercent = rs.getDouble("error_rate_percent"),
                            averageLatencyMillis = rs.getDouble("avg_latency_ms"),
                            timedHits = rs.getInt("timed_hits"),
                        ),
                    )
                }
            }
        }
        return results
    }

    private fun querySlowestChars(
        cteSql: String,
        rangeCutoff: Long?,
        minTimedHits: Int,
    ): List<CharPerformanceSummary> {
        val sql = """
            $cteSql
            SELECT
                c.expected_char AS expected_char,
                SUM(c.attempts) AS attempts,
                SUM(c.typos) AS typos,
                CASE WHEN SUM(c.attempts) > 0 THEN SUM(c.typos) * 100.0 / SUM(c.attempts) ELSE 0.0 END AS error_rate_percent,
                SUM(c.total_latency_ms) * 1.0 / SUM(c.timed_hits) AS avg_latency_ms,
                SUM(c.timed_hits) AS timed_hits
            FROM char_stats c
            JOIN filtered_sessions fs ON fs.id = c.session_id
            GROUP BY c.expected_char
            HAVING SUM(c.timed_hits) >= ?
            ORDER BY (SUM(c.total_latency_ms) * 1.0 / SUM(c.timed_hits)) DESC, SUM(c.timed_hits) DESC, c.expected_char
            LIMIT 10
        """.trimIndent()

        val results = mutableListOf<CharPerformanceSummary>()
        connection.prepareStatement(sql).use { ps ->
            val idx = bindRangeCutoff(ps, rangeCutoff)
            ps.setInt(idx, minTimedHits)
            ps.executeQuery().use { rs ->
                while (rs.next()) {
                    val ch = rs.getString("expected_char").firstOrNull() ?: continue
                    results.add(
                        CharPerformanceSummary(
                            expectedChar = ch,
                            attempts = rs.getInt("attempts"),
                            typos = rs.getInt("typos"),
                            errorRatePercent = rs.getDouble("error_rate_percent"),
                            averageLatencyMillis = rs.getDouble("avg_latency_ms"),
                            timedHits = rs.getInt("timed_hits"),
                        ),
                    )
                }
            }
        }
        return results
    }
}
