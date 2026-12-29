package absaliks.typo

import absaliks.typo.stats.SqliteStatsRepository
import absaliks.typo.stats.defaultStatsDbPath
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState

fun main(args: Array<String>) = application {
    val customTextsPath = args.firstOrNull()?.takeIf { it.isNotBlank() }
        ?: System.getProperty("texts")?.takeIf { it.isNotBlank() }
    val statsDbPath = System.getProperty("statsDb")?.takeIf { it.isNotBlank() }
        ?: defaultStatsDbPath()

    val loadLines: suspend () -> List<String> = remember(customTextsPath) {
        if (customTextsPath != null) {
            { loadTextLines(customTextsPath) }
        } else {
            ::loadTextLines
        }
    }

    val statsRepository = remember(statsDbPath) { SqliteStatsRepository(statsDbPath) }
    DisposableEffect(statsRepository) {
        onDispose { statsRepository.close() }
    }

    Window(
        onCloseRequest = ::exitApplication,
        title = "Typo — Typing Test",
        state = rememberWindowState(width = 980.dp, height = 680.dp),
    ) {
        App(
            loadLines = loadLines,
            statsRepository = statsRepository,
        )
    }
}
