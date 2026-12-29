package absaliks.typo

interface Platform {
    val name: String
}

expect fun getPlatform(): Platform
