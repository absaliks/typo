package absaliks.typo.stats

expect fun currentEpochMillis(): Long

expect fun epochDayLocal(epochMillis: Long): Long

expect fun formatSessionTimestamp(epochMillis: Long): String

expect fun formatShortDate(epochMillis: Long): String

expect fun defaultStatsDbPath(): String
