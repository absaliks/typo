package absaliks.typo

import kotlinx.coroutines.runBlocking
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class TextsLoaderTest {

    @Test
    fun loadsTextLinesFromComposeResources() = runBlocking {
        val lines = loadTextLines()
        assertTrue(lines.isNotEmpty())
        assertTrue(lines.all { it.isNotEmpty() && it == it.trim() })
    }

    @Test
    fun loadsTextLinesFromCustomPath() = runBlocking {
        val tempFile = File.createTempFile("typo-texts-", ".txt")
        try {
            tempFile.writeText("  First line  \n\nSecond line\n")
            assertEquals(listOf("First line", "Second line"), loadTextLines(tempFile.absolutePath))
        } finally {
            tempFile.delete()
        }
    }

    @Test
    fun throwsClearErrorWhenCustomPathDoesNotExist() = runBlocking {
        val missingPath = File(System.getProperty("java.io.tmpdir"), "non-existent-typo-texts-12345.txt").absolutePath
        val error = assertFailsWith<IllegalArgumentException> {
            loadTextLines(missingPath)
        }
        assertTrue(error.message.orEmpty().contains(missingPath))
    }

    @Test
    fun textsResourceIsOnClasspath() {
        val resourcePath = "composeResources/typo.shared.generated.resources/files/texts.txt"
        val stream = javaClass.classLoader.getResourceAsStream(resourcePath)
        assertNotNull(stream, "Expected $resourcePath to be bundled on the JVM classpath")
        stream.bufferedReader(Charsets.UTF_8).use { reader ->
            val lines = parseTextLines(reader.readText())
            assertTrue(lines.isNotEmpty())
        }
    }

    @Test
    fun resolveCustomTextsPathIgnoresFlagsAndFallsBackToProperty() {
        assertNull(resolveCustomTextsPath(arrayOf("--no-sandbox")))
        assertNull(resolveCustomTextsPath(arrayOf("-v", "--flag=value")))
        assertEquals(
            "prop-texts.txt",
            resolveCustomTextsPath(arrayOf("--no-sandbox"), textsProperty = "prop-texts.txt"),
        )
    }

    @Test
    fun resolveCustomTextsPathSelectsPositionalArgWithFlags() {
        assertEquals(
            "custom.txt",
            resolveCustomTextsPath(arrayOf("--no-sandbox", "custom.txt"), textsProperty = "prop-texts.txt"),
        )
    }

    @Test
    fun resolveCustomTextsPathSupportsDoubleDashSeparator() {
        assertEquals(
            "-texts.txt",
            resolveCustomTextsPath(arrayOf("--no-sandbox", "--", "-texts.txt")),
        )
    }

    @Test
    fun resolveCustomTextsPathHandlesEmptyAndBlankArgs() {
        assertNull(resolveCustomTextsPath(emptyArray()))
        assertNull(resolveCustomTextsPath(arrayOf("   ", "")))
        assertNull(resolveCustomTextsPath(arrayOf("   "), textsProperty = "  "))
        assertEquals(
            "prop.txt",
            resolveCustomTextsPath(arrayOf("   ", ""), textsProperty = "prop.txt"),
        )
    }
}
