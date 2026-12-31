package saveit.core

/** @property video codec of the picture, null for sound alone
 *  @property audio codec of the sound, null for a silent file */
data class MediaFile(val url: String, val width: Int?, val height: Int?, val video: String?, val audio: String?, val bitrate: Int? = null)

/** Reads the list of qualities that some sites give as an MPD text. Every quality there is one whole file. */
object Manifest {
    private val ENTRY = Regex("""<Representation\b([^>]*)>.*?<BaseURL>([^<]+)</BaseURL>""", RegexOption.DOT_MATCHES_ALL)

    fun files(text: String): List<MediaFile> = ENTRY.findAll(text).mapNotNull { entry ->
        val (about, address) = entry.destructured
        fun value(name: String) = Regex("""(?<![\w:])$name="([^"]*)"""").find(about)?.groupValues?.get(1)
        val codec = value("codecs") ?: return@mapNotNull null
        val moving = value("mimeType")?.startsWith("video/") ?: return@mapNotNull null
        MediaFile(
            address.trim().replace("&amp;", "&"), value("width")?.toIntOrNull(), value("height")?.toIntOrNull(),
            codec.takeIf { moving }, codec.takeIf { !moving }, value("bandwidth")?.toIntOrNull(),
        )
    }.toList()
}
