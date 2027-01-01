package saveit.core

import java.net.URI
import java.net.URISyntaxException

sealed interface PornhubLink {
    data class Video(val url: String) : PornhubLink
    data class Gif(val id: String, val url: String) : PornhubLink
    data class Playlist(val id: String, val url: String) : PornhubLink

    /** Videos of a model, pornstar, user or channel. */
    data class Profile(val url: String) : PornhubLink
}

/** @property part which video, when one address holds several
 * @property photo a picture and no video
 * @property thumbnail small picture, where the choice is hard without one
 * @property post can hold several photos and videos, which shows only when it is read */
data class ListedVideo(val url: String, val title: String, val part: Int? = null, val photo: Boolean = false,
    val thumbnail: String? = null, val seconds: Int? = null, val post: Boolean = false) {
    val key get() = "$url $part"
}

/** @property next address of the next part, null at the end */
data class ListPage(val videos: List<ListedVideo>, val next: String?)

/** Understands Pornhub addresses and its pages. yt-dlp cannot read the lists, and is refused the video pages on phones. */
object Pornhub {
    private val DOMAINS = listOf("pornhub.com", "pornhub.net", "pornhub.org", "pornhubpremium.com")
    private val PROFILES = setOf("model", "pornstar", "users", "channels")
    private val ID = Regex("[0-9a-zA-Z]+")
    private val NAME = Regex("""[\w.%-]+""")

    // Playlist, channel, model, then the names used on pornstar pages. Any of them can be there but empty.
    private val LISTS = listOf(
        "videoPlaylist", "showAllChanelVideos", "mostRecentVideosSection", "modelMostRecentVideosSection",
        "uploadedVideosSection", "claimedUploadedVideoSection", "videosUploadedSection",
    )
    private val ITEM = Regex("""<li\b[^>]*\bdata-video-vkey="(\w+)"[^>]*>(.*?)(?=<li\b[^>]*\bdata-video-vkey=|$)""", RegexOption.DOT_MATCHES_ALL)
    private val TITLE = Regex("""\btitle="([^"]+)"""")
    private val TOKEN = Regex("""/playlist/viewChunked\?id=\d+&(?:amp;)?token=([\w.=-]+)""")
    private val COUNT = Regex("""\bitemsCount\s*=\s*(\d+)""")

    fun parse(link: String): PornhubLink? {
        val uri = try { URI(link) } catch (_: URISyntaxException) { return null }
        val host = uri.host?.lowercase() ?: return null
        val path = uri.path.orEmpty().split('/').filter(String::isNotEmpty)
        if (host == "thumbzilla.com" || host == "www.thumbzilla.com") {
            return path.getOrNull(1)?.takeIf { path[0] == "video" }?.let { video("pornhub.com", it) }
        }
        val domain = DOMAINS.find { host == it || host.endsWith(".$it") } ?: return null
        // Country addresses show the same videos. One address means one answer and one set of cookies.
        val home = if (domain == "pornhubpremium.com") domain else "pornhub.com"
        parameter(uri, "viewkey")?.let { return video(home, it) }
        val name = path.getOrNull(1) ?: return null
        return when (path[0]) {
            "embed", "shorties" -> video(home, name)
            "gif" -> name.takeIf { it.all(Char::isDigit) }?.let { PornhubLink.Gif(it, "https://www.$home/gif/$it") }
            "playlist" -> name.takeIf { it.all(Char::isDigit) }?.let { PornhubLink.Playlist(it, "https://www.$home/playlist/$it") }
            in PROFILES -> name.takeIf(NAME::matches)?.let { PornhubLink.Profile("https://www.$home/${path[0]}/$it/videos") }
            else -> null
        }
    }

    private fun video(domain: String, id: String) =
        id.takeIf(ID::matches)?.let { PornhubLink.Video("https://www.$domain/view_video.php?viewkey=$it") }

    private fun parameter(uri: URI, name: String) =
        uri.rawQuery?.split('&')?.firstOrNull { it.startsWith("$name=") }?.substringAfter('=')

    /** @param number of this part, starting with 1 */
    fun playlistPage(link: PornhubLink.Playlist, html: String, number: Int, first: String = html): ListPage {
        val videos = videos(if (number == 1) list(html) else html, link.url) // Later parts are the bare list.
        val token = TOKEN.find(first)?.groupValues?.get(1)
        val total = COUNT.find(first)?.groupValues?.get(1)?.toInt() ?: 0
        val more = token != null && videos.isNotEmpty() && number * PLAYLIST_PART < total
        val home = link.url.substringBefore("/playlist/")
        return ListPage(videos, if (more) "$home/playlist/viewChunked?id=${link.id}&token=$token&page=${number + 1}" else null)
    }

    fun profilePage(link: PornhubLink.Profile, html: String, number: Int): ListPage {
        val videos = videos(list(html), link.url)
        val more = videos.isNotEmpty() && Regex("""[?&;]page=${number + 1}\b""").containsMatchIn(html)
        return ListPage(videos, if (more) "${link.url}?page=${number + 1}" else null)
    }

    /** Address of the moving picture as MP4, to be asked for with the page as referrer. The page also holds related GIFs, so the number has to match. */
    fun gifFile(link: PornhubLink.Gif, html: String): String? =
        Regex("""https://[\w.-]+\.phncdn\.com/[^"'\s\\<>]*/${link.id}a?\.mp4[^"'\s\\<>]*""").find(html)?.value?.let(::unescape)

    fun title(html: String): String? = Regex("""<meta\b[^>]*\bname="twitter:title"[^>]*\bcontent="([^"]+)"""").find(html)?.groupValues?.get(1)?.let(::unescape)

    fun isVideoServer(address: String): Boolean {
        val uri = try { URI(address) } catch (_: URISyntaxException) { return false }
        val host = uri.host?.lowercase() ?: return false
        return uri.scheme == "https" && (host.endsWith(".phncdn.com") || DOMAINS.any { host.endsWith(".$it") })
    }

    /** For a page that arrived but holds no video. */
    fun whyNoVideo(html: String): Failure = when {
        Regex("""class=["']geoBlocked["']|>\s*This content is unavailable in your country""").containsMatchIn(html) -> Failure.BLOCKED
        Regex("""\bid=["']lockedPlayer""").containsMatchIn(html) -> Failure.SIGN_IN
        Regex("""class=["'](?:[^"']*\s)?(?:removed|userMessageSection|noVideo)[\s"']""").containsMatchIn(html) -> Failure.GONE
        else -> Failure.SITE_CHANGED
    }

    private fun videos(html: String, page: String): List<ListedVideo> {
        val home = page.split('/').take(3).joinToString("/")
        return ITEM.findAll(html).map { item ->
            val (id, body) = item.destructured
            ListedVideo("$home/view_video.php?viewkey=$id", TITLE.find(body)?.groupValues?.get(1)?.let(::unescape) ?: id)
        }.distinctBy(ListedVideo::url).toList()
    }

    /** The page's own videos, without menus and recommendations. */
    private fun list(html: String): String {
        val lists = LISTS.mapNotNull { id ->
            val start = html.indexOf("id=\"$id\"").takeIf { it >= 0 } ?: return@mapNotNull null
            val end = html.indexOf("</ul>", start)
            if (end < 0) html.substring(start) else html.substring(start, end)
        }
        return lists.firstOrNull(ITEM::containsMatchIn) .orEmpty()
    }

    private val ENTITY = Regex("&(#x?[0-9a-fA-F]+|amp|quot|apos|lt|gt);")
    private fun unescape(text: String) = ENTITY.replace(text) { match ->
        when (val name = match.groupValues[1]) {
            "amp" -> "&"
            "quot" -> "\""
            "apos" -> "'"
            "lt" -> "<"
            "gt" -> ">"
            else -> {
                val code = if (name[1] == 'x') name.drop(2).toIntOrNull(16) else name.drop(1).toIntOrNull()
                if (code != null && Character.isValidCodePoint(code)) String(Character.toChars(code)) else match.value
            }
        }
    }

    private const val PLAYLIST_PART = 40
}
