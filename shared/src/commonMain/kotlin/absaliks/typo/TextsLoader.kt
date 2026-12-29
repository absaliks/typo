package absaliks.typo

import typo.shared.generated.resources.Res

internal expect suspend fun readTextsFile(path: String): String

suspend fun loadTextLines(): List<String> =
    parseTextLines(Res.readBytes("files/texts.txt").decodeToString())

suspend fun loadTextLines(path: String): List<String> =
    parseTextLines(readTextsFile(path))

internal fun parseTextLines(rawText: String): List<String> =
    rawText.lineSequence()
        .map { it.trim() }
        .filter { it.isNotEmpty() }
        .toList()
