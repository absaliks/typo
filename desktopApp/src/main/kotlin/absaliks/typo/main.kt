package absaliks.typo

import androidx.compose.runtime.remember
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState

fun main(args: Array<String>) = application {
    val customTextsPath = args.firstOrNull()?.takeIf { it.isNotBlank() }
        ?: System.getProperty("texts")?.takeIf { it.isNotBlank() }
    val loadLines: suspend () -> List<String> = remember(customTextsPath) {
        if (customTextsPath != null) {
            { loadTextLines(customTextsPath) }
        } else {
            ::loadTextLines
        }
    }

    Window(
        onCloseRequest = ::exitApplication,
        title = "Typo — Typing Test",
        state = rememberWindowState(width = 900.dp, height = 520.dp),
    ) {
        App(loadLines = loadLines)
    }
}
