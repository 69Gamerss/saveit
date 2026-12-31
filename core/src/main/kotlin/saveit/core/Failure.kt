package saveit.core

enum class Failure {
    SIGN_IN, GONE, BLOCKED, SITE_CHANGED, NO_INTERNET, NO_SPACE, UNSUPPORTED, PHOTO, UNKNOWN;

    companion object {
        // First match wins, so the more certain reasons come first.
        private val SIGNS = listOf(
            PHOTO to listOf("only a photo"),
            NO_SPACE to listOf("no space left", "errno 28"),
            NO_INTERNET to listOf("failed to resolve", "name resolution", "no address associated", "network is unreachable", "timed out", "connection refused"),
            UNSUPPORTED to listOf("unsupported url", "is not a valid url", "drm protected"),
            BLOCKED to listOf("ip address is blocked", "not available from your location", "not available in your country", "geo restriction", "http error 429", "http error 451"),
            GONE to listOf("has been disabled", "flagged for verification", "has been removed", "video unavailable", "http error 404", "http error 410", "story is gone"),
            SIGN_IN to listOf("logged-in", "logged in", "login required", "require login", "log in", "sign in", "--cookies", "private"),
            SITE_CHANGED to listOf("cannot parse data", "unable to extract", "please report this issue", "http error 403", "no video formats found"),
        )

        fun of(output: String): Failure {
            val text = output.lineSequence().filter { "ERROR" in it }.joinToString("\n").ifEmpty { output }.lowercase()
            return SIGNS.firstOrNull { (_, signs) -> signs.any(text::contains) }?.first ?: UNKNOWN
        }
    }
}
