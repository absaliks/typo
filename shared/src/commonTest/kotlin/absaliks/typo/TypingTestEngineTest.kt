package absaliks.typo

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
        for ((index, ch) in "cat".withIndex()) {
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
    }
}
