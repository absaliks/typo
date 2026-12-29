package absaliks.typo.stats

import java.io.File
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

private val sessionTimestampFormatter: DateTimeFormatter =
    DateTimeFormatter.ofPattern("MMM d, HH:mm", Locale.ENGLISH)

private val shortDateFormatter: DateTimeFormatter =
    DateTimeFormatter.ofPattern("MMM d", Locale.ENGLISH)

actual fun currentEpochMillis(): Long = System.currentTimeMillis()

actual fun epochDayLocal(epochMillis: Long): Long =
    Instant.ofEpochMilli(epochMillis)
        .atZone(ZoneId.systemDefault())
        .toLocalDate()
        .toEpochDay()

actual fun formatSessionTimestamp(epochMillis: Long): String =
    Instant.ofEpochMilli(epochMillis)
        .atZone(ZoneId.systemDefault())
        .format(sessionTimestampFormatter)

actual fun formatShortDate(epochMillis: Long): String =
    Instant.ofEpochMilli(epochMillis)
        .atZone(ZoneId.systemDefault())
        .format(shortDateFormatter)

actual fun defaultStatsDbPath(): String {
    val osName = System.getProperty("os.name").orEmpty().lowercase(Locale.ENGLISH)
    val userHome = System.getProperty("user.home").orEmpty()
    val baseDir = when {
        osName.contains("win") -> {
            System.getenv("APPDATA")?.takeIf { it.isNotBlank() }
                ?: File(userHome, "AppData/Roaming").path
        }

        osName.contains("mac") -> {
            File(userHome, "Library/Application Support").path
        }

        else -> {
            System.getenv("XDG_DATA_HOME")?.takeIf { it.isNotBlank() }
                ?: File(userHome, ".local/share").path
        }
    }
    return File(baseDir, "typo/stats.db").absolutePath
}
