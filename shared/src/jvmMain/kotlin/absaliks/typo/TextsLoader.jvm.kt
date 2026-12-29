package absaliks.typo

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

internal actual suspend fun readTextsFile(path: String): String = withContext(Dispatchers.IO) {
    val file = File(path)
    require(file.isFile) { "Texts file not found: $path" }
    file.readText(Charsets.UTF_8)
}
