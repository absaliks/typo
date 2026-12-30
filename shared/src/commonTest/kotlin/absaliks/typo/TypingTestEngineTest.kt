package absaliks.typo

import absaliks.typo.stats.InMemoryStatsRepository
import absaliks.typo.stats.SessionRecord
import absaliks.typo.stats.StatsRange
import absaliks.typo.stats.WordRankingFilter
import absaliks.typo.stats.computePracticeStreaks
import absaliks.typo.stats.computeProgressionDeltas
import absaliks.typo.stats.formatFileSize
import kotlinx.coroutines.runBlocking
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class TypingTestEngineTest {

    @Test
    fun parseTextLinesTrimsAndFiltersBlankLines() {
        val raw = "  First line  \n\n   \r\nSecond line\n\t\nThird line  "
        assertEquals(
            listOf("First line", "Second line", "Third line"),
            parseTextLines(raw),
        )
    }

    @Test
    fun createSessionSplitsWordsOnWhitespaceAndStartsIdle() {
        val state = TypingTestEngine.createSession("  hello   world\tfoo  ", sessionId = 3)
        assertEquals(3, state.sessionId)
        assertEquals(listOf("hello", "world", "foo"), state.words)
        assertEquals("hello", state.currentWord)
        assertEquals(listOf("hello", "world", "foo"), state.remainingWords)
        assertEquals(TypingTestStatus.IDLE, state.status)
        assertEquals(0, state.typoCount)
        assertEquals(0, state.totalKeystrokes)
        assertNull(state.startTimeMillis)
        assertNull(state.endTimeMillis)
        assertNull(state.stats)
        assertEquals(15, state.targetLength)
    }

    @Test
    fun firstKeyPressStartsTimerAndSetsRunning() {
        var state = TypingTestEngine.createSession("hello world")
        state = TypingTestEngine.onInputChanged(state, "h", nowMillis = 1_000L)
        assertEquals(TypingTestStatus.RUNNING, state.status)
        assertEquals(1_000L, state.startTimeMillis)
        assertEquals(1, state.totalKeystrokes)
        assertEquals(0, state.typoCount)
        assertFalse(state.isError)
    }

    @Test
    fun typoOnFirstCharStartsTimerAndRecordsTypo() {
        var state = TypingTestEngine.createSession("hello world")
        state = TypingTestEngine.onInputChanged(state, "x", nowMillis = 2_500L)
        assertEquals(TypingTestStatus.RUNNING, state.status)
        assertEquals(2_500L, state.startTimeMillis)
        assertEquals(1, state.totalKeystrokes)
        assertEquals(1, state.typoCount)
        assertTrue(state.isError)
    }

    @Test
    fun typingCorrectWordAndSpaceRemovesWordAndClearsInput() {
        var state = TypingTestEngine.createSession("cat dog")
        for (index in "cat".indices) {
            state = TypingTestEngine.onInputChanged(state, "cat".substring(0, index + 1), nowMillis = 100L + index)
        }
        assertEquals("cat", state.input)
        assertFalse(state.isError)

        state = TypingTestEngine.onInputChanged(state, "cat ", nowMillis = 200L)
        assertEquals("", state.input)
        assertEquals(1, state.currentWordIndex)
        assertEquals("dog", state.currentWord)
        assertEquals(listOf("dog"), state.remainingWords)
        assertEquals(4, state.totalKeystrokes)
        assertEquals(0, state.typoCount)
        assertEquals(0.5f, state.progress)
    }

    @Test
    fun errorStateAndTypoPersistenceAcrossBackspace() {
        var state = TypingTestEngine.createSession("cat dog")
        state = TypingTestEngine.onInputChanged(state, "c", nowMillis = 0L)
        state = TypingTestEngine.onInputChanged(state, "cx", nowMillis = 100L)
        assertTrue(state.isError)
        assertEquals(2, state.totalKeystrokes)
        assertEquals(1, state.typoCount)

        // Backspace clears visual error, adds no keystrokes/typos, keeps recorded typo
        state = TypingTestEngine.onInputChanged(state, "c", nowMillis = 200L)
        assertFalse(state.isError)
        assertEquals(2, state.totalKeystrokes)
        assertEquals(1, state.typoCount)

        // Extra character past end of word triggers error and typo
        state = TypingTestEngine.onInputChanged(state, "ca", nowMillis = 300L)
        state = TypingTestEngine.onInputChanged(state, "cat", nowMillis = 400L)
        state = TypingTestEngine.onInputChanged(state, "catz", nowMillis = 500L)
        assertTrue(state.isError)
        assertEquals(5, state.totalKeystrokes)
        assertEquals(2, state.typoCount)

        // Premature space also triggers error and typo
        state = TypingTestEngine.onInputChanged(state, "ca", nowMillis = 600L)
        state = TypingTestEngine.onInputChanged(state, "ca ", nowMillis = 700L)
        assertTrue(state.isError)
        assertEquals(6, state.totalKeystrokes)
        assertEquals(3, state.typoCount)
    }

    @Test
    fun midWordEditChecksOnlyInsertedRange() {
        var state = TypingTestEngine.createSession("abcd efg")
        state = TypingTestEngine.onInputChanged(state, "a", nowMillis = 0L)
        state = TypingTestEngine.onInputChanged(state, "ac", nowMillis = 100L)
        assertEquals(2, state.totalKeystrokes)
        assertEquals(1, state.typoCount)

        // Insert 'b' between 'a' and 'c' -> "abc"
        state = TypingTestEngine.onInputChanged(state, "abc", nowMillis = 200L)
        assertFalse(state.isError)
        assertEquals(3, state.totalKeystrokes)
        assertEquals(1, state.typoCount)
    }

    @Test
    fun completingFinalWordFinishesAndComputesExactMetrics() {
        // Line "hi me" has targetLength = 5
        var state = TypingTestEngine.createSession("hi me")
        state = TypingTestEngine.onInputChanged(state, "h", nowMillis = 1_000L)
        state = TypingTestEngine.onInputChanged(state, "hi", nowMillis = 1_500L)
        state = TypingTestEngine.onInputChanged(state, "hi ", nowMillis = 2_000L)
        state = TypingTestEngine.onInputChanged(state, "m", nowMillis = 2_500L)
        state = TypingTestEngine.onInputChanged(state, "mx", nowMillis = 3_000L) // typo
        state = TypingTestEngine.onInputChanged(state, "m", nowMillis = 3_500L)
        state = TypingTestEngine.onInputChanged(state, "me", nowMillis = 4_000L) // 3s elapsed

        assertEquals(TypingTestStatus.FINISHED, state.status)
        assertEquals("", state.input)
        assertTrue(state.remainingWords.isEmpty())
        assertEquals(1f, state.progress)
        assertEquals(4_000L, state.endTimeMillis)

        val stats = assertNotNull(state.stats)
        assertEquals(5, stats.completedChars)
        assertEquals(3_000L, stats.elapsedMillis)
        assertEquals(100, stats.charsPerMinute) // 5 * 60_000 / 3_000
        assertEquals(6, stats.totalKeystrokes) // h, i, ' ', m, x, e
        assertEquals(1, stats.typoCount)
        assertEquals(83.3, stats.accuracyPercent, absoluteTolerance = 0.05)
        assertEquals("83.3%", TypingTestEngine.formatAccuracy(stats.accuracyPercent))
        assertEquals("3.0s", TypingTestEngine.formatDurationSeconds(stats.elapsedMillis))
    }

    @Test
    fun inputAfterFinishedAndNewlinesAreIgnored() {
        var state = TypingTestEngine.createSession("go")
        state = TypingTestEngine.onInputChanged(state, "\n\r", nowMillis = 500L)
        assertEquals(TypingTestStatus.IDLE, state.status)
        assertNull(state.startTimeMillis)

        state = TypingTestEngine.onInputChanged(state, "g", nowMillis = 1_000L)
        state = TypingTestEngine.onInputChanged(state, "go", nowMillis = 2_000L)
        assertEquals(TypingTestStatus.FINISHED, state.status)

        val afterFinished = TypingTestEngine.onInputChanged(state, "extra", nowMillis = 5_000L)
        assertEquals(state, afterFinished)
    }

    @Test
    fun pickRandomLineAvoidsExcludedLineAndHandlesEdgeCases() {
        assertEquals("", TypingTestEngine.pickRandomLine(emptyList()))
        assertEquals("only", TypingTestEngine.pickRandomLine(listOf("only"), excludeLine = "only"))

        val lines = listOf("first", "second", "third")
        repeat(20) { seed ->
            val picked = TypingTestEngine.pickRandomLine(
                lines = lines,
                excludeLine = "second",
                random = Random(seed),
            )
            assertNotEquals("second", picked)
            assertTrue(picked in lines)
        }
    }

    @Test
    fun formattingHelpersRoundAndClamp() {
        assertEquals("0.0%", TypingTestEngine.formatAccuracy(-5.0))
        assertEquals("100.0%", TypingTestEngine.formatAccuracy(105.0))
        assertEquals("95.7%", TypingTestEngine.formatAccuracy(95.66))
        assertEquals("0.0s", TypingTestEngine.formatDurationSeconds(-200L))
        assertEquals("12.4s", TypingTestEngine.formatDurationSeconds(12_360L))
        assertEquals("0.0", TypingTestEngine.formatOneDecimal(0.0))
        assertEquals("-2.5", TypingTestEngine.formatOneDecimal(-2.5))
        assertEquals("12.4", TypingTestEngine.formatOneDecimal(12.36))
        assertEquals("0", TypingTestEngine.formatCount(0L))
        assertEquals("999", TypingTestEngine.formatCount(999L))
        assertEquals("1,234,567", TypingTestEngine.formatCount(1_234_567L))
        assertEquals("42s", TypingTestEngine.formatTotalPracticeTime(42_000L))
        assertEquals("13m 24s", TypingTestEngine.formatTotalPracticeTime(804_000L))
        assertEquals("1h 12m", TypingTestEngine.formatTotalPracticeTime(4_320_000L))
        assertEquals("420 ms", TypingTestEngine.formatWordDuration(420L))
        assertEquals("1.4s", TypingTestEngine.formatWordDuration(1_400L))
    }

    @Test
    fun formatFileSizeFormatsUnitsAndPromotesBoundaries() {
        assertEquals("0 B", formatFileSize(-10L))
        assertEquals("0 B", formatFileSize(0L))
        assertEquals("512 B", formatFileSize(512L))
        assertEquals("1023 B", formatFileSize(1023L))
        assertEquals("1.0 KB", formatFileSize(1024L))
        assertEquals("1.5 KB", formatFileSize(1536L))
        assertEquals("1.0 MB", formatFileSize(1_048_575L))
        assertEquals("1.0 MB", formatFileSize(1_048_576L))
        assertEquals("1.5 MB", formatFileSize(1_572_864L))
        assertEquals("1.0 GB", formatFileSize(1_073_741_824L))
        assertEquals("1.0 TB", formatFileSize(1_099_511_627_776L))
    }

    @Test
    fun constantCadenceTypingHasZeroPositionBiasAndPerfectConsistency() {
        var state = TypingTestEngine.createSession("ab cd ef")
        var time = 1_000L
        val step = 200L
        val sequence = listOf(
            "a", "ab", "ab ",
            "c", "cd", "cd ",
            "e", "ef",
        )
        for (input in sequence) {
            state = TypingTestEngine.onInputChanged(state, input, nowMillis = time)
            time += step
        }

        val stats = assertNotNull(state.stats)
        assertEquals(3, stats.wordCount)
        assertEquals(3, stats.wordResults.size)
        stats.wordResults.forEach { word ->
            assertEquals(300, word.charsPerMinute)
            assertEquals(0, word.typoCount)
            assertEquals(0, word.backspaceCount)
        }
        assertEquals(100.0, stats.consistencyPercent, absoluteTolerance = 0.01)
        assertEquals(343, stats.charsPerMinute) // 8 * 60_000 / 1_400 = 342.86 -> 343
        assertEquals(343, stats.burstCharsPerMinute)
        assertEquals(200.0, stats.avgInterKeyMillis, absoluteTolerance = 0.01)
        assertEquals(200L, stats.maxPauseMillis)
    }

    @Test
    fun unevenCadenceTracksRawBurstConsistencyBackspacesAndErrorWords() {
        var state = TypingTestEngine.createSession("cat dog bird")
        // Word 1: "cat" fast
        state = TypingTestEngine.onInputChanged(state, "c", nowMillis = 0L)
        state = TypingTestEngine.onInputChanged(state, "ca", nowMillis = 100L)
        state = TypingTestEngine.onInputChanged(state, "cat", nowMillis = 200L)
        state = TypingTestEngine.onInputChanged(state, "cat ", nowMillis = 300L)
        // Word 2: "dog" with pause, typo, and backspace
        state = TypingTestEngine.onInputChanged(state, "d", nowMillis = 1_300L) // 1000ms pause
        state = TypingTestEngine.onInputChanged(state, "dx", nowMillis = 1_500L) // typo
        state = TypingTestEngine.onInputChanged(state, "d", nowMillis = 1_650L) // backspace
        state = TypingTestEngine.onInputChanged(state, "do", nowMillis = 1_800L)
        state = TypingTestEngine.onInputChanged(state, "dog", nowMillis = 1_950L)
        state = TypingTestEngine.onInputChanged(state, "dog ", nowMillis = 2_100L)
        // Word 3: "bird"
        state = TypingTestEngine.onInputChanged(state, "b", nowMillis = 2_200L)
        state = TypingTestEngine.onInputChanged(state, "bi", nowMillis = 2_300L)
        state = TypingTestEngine.onInputChanged(state, "bir", nowMillis = 2_400L)
        state = TypingTestEngine.onInputChanged(state, "bird", nowMillis = 2_500L)

        val stats = assertNotNull(state.stats)
        assertEquals(12, stats.completedChars)
        assertEquals(3, stats.wordCount)
        assertEquals(1, stats.backspaceCount)
        assertEquals(1, stats.deletedChars)
        assertEquals(1, stats.errorWordCount)
        assertEquals(1_000L, stats.maxPauseMillis)
        assertEquals(stats.charsPerMinute / 5.0, stats.wordsPerMinute, absoluteTolerance = 0.001)
        assertTrue(stats.rawCharsPerMinute > stats.charsPerMinute)
        assertTrue(stats.consistencyPercent < 100.0)
        assertEquals(1, stats.wordResults[1].typoCount)
        assertEquals(1, stats.wordResults[1].backspaceCount)
        assertEquals(0, stats.wordResults[0].typoCount)
        assertEquals(0, stats.wordResults[2].typoCount)
    }

    @Test
    fun normalizeWordStripsOuterPunctuationAndLowercases() {
        assertEquals("valley", TypingTestEngine.normalizeWord("valley,"))
        assertEquals("the", TypingTestEngine.normalizeWord("The"))
        assertEquals("light-years", TypingTestEngine.normalizeWord("\"light-years!\""))
        assertEquals("don't", TypingTestEngine.normalizeWord("don't."))
        assertEquals("---", TypingTestEngine.normalizeWord("---"))
    }

    @Test
    fun charResultsCaptureAttemptsTyposLatencyAndFinalCharacter() {
        var state = TypingTestEngine.createSession("hi me")
        state = TypingTestEngine.onInputChanged(state, "h", nowMillis = 1_000L)
        state = TypingTestEngine.onInputChanged(state, "hi", nowMillis = 1_200L) // 'i' timed 200ms
        state = TypingTestEngine.onInputChanged(state, "hi ", nowMillis = 1_400L)
        state = TypingTestEngine.onInputChanged(state, "m", nowMillis = 1_650L) // 'm' timed 250ms
        state = TypingTestEngine.onInputChanged(state, "mx", nowMillis = 1_800L) // 'e' typo
        state = TypingTestEngine.onInputChanged(state, "m", nowMillis = 1_900L)
        state = TypingTestEngine.onInputChanged(state, "me", nowMillis = 2_200L) // 'e' correct timed 300ms

        val stats = assertNotNull(state.stats)
        val byChar = stats.charResults.associateBy { it.expectedChar }

        val h = assertNotNull(byChar['h'])
        assertEquals(1, h.attempts)
        assertEquals(0, h.typos)
        assertEquals(0, h.timedHits)

        val i = assertNotNull(byChar['i'])
        assertEquals(1, i.attempts)
        assertEquals(0, i.typos)
        assertEquals(1, i.timedHits)
        assertEquals(200L, i.totalLatencyMillis)

        val e = assertNotNull(byChar['e'])
        assertEquals(2, e.attempts)
        assertEquals(1, e.typos)
        assertEquals(1, e.timedHits)
        assertEquals(300L, e.totalLatencyMillis)
    }

    @Test
    fun singleWordSessionHandlesShortAndNormalWords() {
        var oneChar = TypingTestEngine.createSession("a")
        oneChar = TypingTestEngine.onInputChanged(oneChar, "a", nowMillis = 500L)
        val oneCharStats = assertNotNull(oneChar.stats)
        assertEquals(1, oneCharStats.wordCount)
        assertEquals(0, oneCharStats.wordResults.single().effectiveChars)
        assertEquals(0, oneCharStats.wordResults.single().charsPerMinute)
        assertEquals(100.0, oneCharStats.consistencyPercent, absoluteTolerance = 0.01)

        var normalWord = TypingTestEngine.createSession("go")
        normalWord = TypingTestEngine.onInputChanged(normalWord, "g", nowMillis = 1_000L)
        normalWord = TypingTestEngine.onInputChanged(normalWord, "go", nowMillis = 1_200L)
        val normalStats = assertNotNull(normalWord.stats)
        assertEquals(1, normalStats.wordResults.single().effectiveChars)
        assertEquals(300, normalStats.wordResults.single().charsPerMinute)
    }

    @Test
    fun practiceStreaksHandleEmptyAliveBrokenAndLongestRuns() {
        val dayMs = 86_400_000L
        val toDay: (Long) -> Long = { it / dayMs }

        assertEquals(0 to 0, computePracticeStreaks(emptyList(), nowEpochMs = 10 * dayMs, toEpochDay = toDay))
        assertEquals(1 to 1, computePracticeStreaks(listOf(10 * dayMs), nowEpochMs = 10 * dayMs, toEpochDay = toDay))

        // Consecutive days ending today (with multiple sessions on same day)
        assertEquals(
            3 to 3,
            computePracticeStreaks(
                listOf(8 * dayMs, 9 * dayMs, 9 * dayMs + 500L, 10 * dayMs),
                nowEpochMs = 10 * dayMs,
                toEpochDay = toDay,
            ),
        )

        // Alive streak ending yesterday
        assertEquals(
            2 to 2,
            computePracticeStreaks(
                listOf(8 * dayMs, 9 * dayMs),
                nowEpochMs = 10 * dayMs,
                toEpochDay = toDay,
            ),
        )

        // Broken streak (2+ days ago), longer historical run
        assertEquals(
            0 to 3,
            computePracticeStreaks(
                listOf(1 * dayMs, 2 * dayMs, 3 * dayMs, 7 * dayMs, 8 * dayMs),
                nowEpochMs = 10 * dayMs,
                toEpochDay = toDay,
            ),
        )
    }

    @Test
    fun progressionDeltasRequireFourSessionsAndTrackDirection() {
        fun rec(id: Long, cpm: Int, acc: Double) = SessionRecord(
            id = id,
            completedAtEpochMs = id * 1_000L,
            sourceLine = "test",
            completedChars = 10,
            wordCount = 2,
            elapsedMillis = 2_000L,
            charsPerMinute = cpm,
            rawCharsPerMinute = cpm,
            burstCharsPerMinute = cpm,
            wordsPerMinute = cpm / 5.0,
            accuracyPercent = acc,
            consistencyPercent = 95.0,
            typoCount = 0,
            totalKeystrokes = 10,
            backspaceCount = 0,
            deletedChars = 0,
            errorWordCount = 0,
            avgInterKeyMillis = 200.0,
            maxPauseMillis = 250L,
        )

        assertEquals(null to null, computeProgressionDeltas(listOf(rec(1, 200, 90.0), rec(2, 220, 92.0), rec(3, 240, 94.0))))

        val [upCpm, upAcc] = computeProgressionDeltas(
            listOf(rec(1, 200, 90.0), rec(2, 210, 91.0), rec(3, 260, 96.0), rec(4, 270, 97.0)),
        )
        assertEquals(60.0, assertNotNull(upCpm), absoluteTolerance = 0.01)
        assertEquals(6.0, assertNotNull(upAcc), absoluteTolerance = 0.01)

        val [downCpm, downAcc] = computeProgressionDeltas(
            listOf(rec(1, 300, 98.0), rec(2, 290, 97.0), rec(3, 240, 92.0), rec(4, 230, 91.0)),
        )
        assertEquals(-60.0, assertNotNull(downCpm), absoluteTolerance = 0.01)
        assertEquals(-6.0, assertNotNull(downAcc), absoluteTolerance = 0.01)
    }

    @Test
    fun inMemoryStatsRepositoryRoundTripsAndFilters() = runBlocking {
        val repo = InMemoryStatsRepository()
        val now = 100L * 86_400_000L

        var s1 = TypingTestEngine.createSession("Valley, hi")
        s1 = TypingTestEngine.onInputChanged(s1, "V", 0L)
        s1 = TypingTestEngine.onInputChanged(s1, "Va", 100L)
        s1 = TypingTestEngine.onInputChanged(s1, "Val", 200L)
        s1 = TypingTestEngine.onInputChanged(s1, "Vall", 300L)
        s1 = TypingTestEngine.onInputChanged(s1, "Valle", 400L)
        s1 = TypingTestEngine.onInputChanged(s1, "Valley", 500L)
        s1 = TypingTestEngine.onInputChanged(s1, "Valley,", 600L)
        s1 = TypingTestEngine.onInputChanged(s1, "Valley, ", 700L)
        s1 = TypingTestEngine.onInputChanged(s1, "h", 800L)
        s1 = TypingTestEngine.onInputChanged(s1, "hi", 1_000L)

        repo.recordSession(now, s1.sourceLine, assertNotNull(s1.stats))
        assertEquals(1, repo.getAllTimeSessionCount())
        assertNotNull(repo.getAllTimeBestCpm())
        assertNull(repo.databasePath)

        val snapshot = repo.loadStats(
            range = StatsRange.ALL_TIME,
            wordFilter = WordRankingFilter(minWordLength = 3, minOccurrences = 1),
            nowEpochMs = now,
        )
        assertEquals(1, snapshot.summary.sessionCount)
        assertEquals(listOf("valley"), snapshot.fastestWords.map { it.word })
        assertNull(snapshot.databaseInfo)

        repo.clearAll()
        assertEquals(0, repo.getAllTimeSessionCount())
        assertNull(repo.getAllTimeBestCpm())
    }

    @Test
    fun inMemoryStatsRepositoryDeleteSessionRemovesOnlyTargetSession() = runBlocking {
        val repo = InMemoryStatsRepository()
        val now = 100L * 86_400_000L

        var first = TypingTestEngine.createSession("alpha")
        first = TypingTestEngine.onInputChanged(first, "a", 0L)
        first = TypingTestEngine.onInputChanged(first, "al", 200L)
        first = TypingTestEngine.onInputChanged(first, "alp", 400L)
        first = TypingTestEngine.onInputChanged(first, "alph", 600L)
        first = TypingTestEngine.onInputChanged(first, "alpha", 800L)
        val firstStats = assertNotNull(first.stats)

        var second = TypingTestEngine.createSession("quartz")
        second = TypingTestEngine.onInputChanged(second, "q", 0L)
        second = TypingTestEngine.onInputChanged(second, "qx", 50L)
        second = TypingTestEngine.onInputChanged(second, "q", 100L)
        second = TypingTestEngine.onInputChanged(second, "qu", 150L)
        second = TypingTestEngine.onInputChanged(second, "qua", 200L)
        second = TypingTestEngine.onInputChanged(second, "quar", 250L)
        second = TypingTestEngine.onInputChanged(second, "quart", 300L)
        second = TypingTestEngine.onInputChanged(second, "quartz", 350L)
        val secondStats = assertNotNull(second.stats)

        val firstId = repo.recordSession(now, first.sourceLine, firstStats)
        val secondId = repo.recordSession(now + 1_000L, second.sourceLine, secondStats)
        assertEquals(2, repo.getAllTimeSessionCount())
        assertEquals(secondStats.charsPerMinute, repo.getAllTimeBestCpm())

        assertTrue(repo.deleteSession(secondId))
        assertFalse(repo.deleteSession(secondId))
        assertEquals(1, repo.getAllTimeSessionCount())
        assertEquals(firstStats.charsPerMinute, repo.getAllTimeBestCpm())

        val snapshot = repo.loadStats(
            range = StatsRange.ALL_TIME,
            wordFilter = WordRankingFilter(minWordLength = 1, minOccurrences = 1),
            nowEpochMs = now + 2_000L,
        )
        assertEquals(listOf(firstId), snapshot.sessionsChronological.map { it.id })
        assertEquals(listOf("alpha"), snapshot.fastestWords.map { it.word })
        assertTrue(snapshot.mostMistypedChars.isEmpty())
    }
}
