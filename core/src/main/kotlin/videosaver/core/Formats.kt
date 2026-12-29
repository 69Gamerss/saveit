package videosaver.core

data class Format(val width: Int?, val height: Int?, val hasVideo: Boolean = true)

sealed interface Choice {
    /** @property lines the shorter side, as in "1080p"; null for the best there is */
    data class Video(val lines: Int?) : Choice
    data object Audio : Choice
}

object Formats {
    private val NAMES = listOf(144, 240, 360, 480, 720, 1080, 1440, 2160, 4320)

    /** Qualities to offer, best first. An upright 1080x1920 video is 1080p, so the shorter side counts. */
    fun qualities(formats: List<Format>): List<Int> = formats.filter(Format::hasVideo).mapNotNull { format ->
        val lines = listOfNotNull(format.width, format.height).filter { it > 0 }.minOrNull() ?: return@mapNotNull null
        // Sites round: 1078 or 426 lines are sold as 1080p and 480p or 360p.
        NAMES.minBy { kotlin.math.abs(it - lines) }.takeIf { kotlin.math.abs(it - lines) <= it / 10 } ?: lines
    }.distinct().sortedDescending()

    /** Options for yt-dlp. "res" is the shorter side there too. H.264 and AAC play on every phone. */
    fun options(choice: Choice): List<String> = when (choice) {
        is Choice.Video -> listOf(
            "-f", "bv*+ba/b",
            "-S", (if (choice.lines == null) "res" else "res:${choice.lines}") + ",vcodec:h264,acodec:aac",
            "--merge-output-format", "mp4",
        )
        Choice.Audio -> listOf("-f", "ba/b", "-x", "--audio-format", "m4a")
    }
}
