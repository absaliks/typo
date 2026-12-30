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

fun resolveCustomTextsPath(
    args: Array<String>,
    textsProperty: String? = null,
): String? {
    var afterDoubleDash = false
    val positionalArg = args.firstNotNullOfOrNull { arg ->
        when {
            afterDoubleDash -> arg.takeIf { it.isNotBlank() }
            arg == "--" -> {
                afterDoubleDash = true
                null
            }
            arg.startsWith("-") -> null
            else -> arg.takeIf { it.isNotBlank() }
        }
    }
    return positionalArg ?: textsProperty?.takeIf { it.isNotBlank() }
}
