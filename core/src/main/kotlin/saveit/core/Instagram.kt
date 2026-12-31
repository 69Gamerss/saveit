package saveit.core

import java.net.URI
import java.net.URISyntaxException
import java.util.Base64

/** @property item number of one photo or video, null for all of them */
sealed interface InstagramLink {
    val item: String?
    /** Page that holds all items. */
    val page: String
    fun only(item: String): String

    data class Story(val user: String, override val item: String?) : InstagramLink {
        override val page get() = "https://www.instagram.com/stories/$user/" + (item?.let { "$it/" } ?: "")
        override fun only(item: String) = "https://www.instagram.com/stories/$user/$item/"
    }

    data class Highlight(val id: String, override val item: String?) : InstagramLink {
        override val page get() = "https://www.instagram.com/stories/highlights/$id/"
        // The site has no address for one item of a highlight, so this one is our own.
        override fun only(item: String) = "$page#$item"
    }
}

/** Understands addresses of Instagram stories and highlights. yt-dlp does not know the shared form of highlights, and fails on stories. */
object Instagram {
    private val NUMBER = Regex("""\d{1,30}""")
    private val NAME = Regex("""[\w.]{1,40}""")
    private val SHARED = Regex("""highlight:(\d{1,30})""")

    fun parse(link: String): InstagramLink? {
        val uri = try { URI(link) } catch (_: URISyntaxException) { return null }
        val host = uri.host?.lowercase() ?: return null
        if (host != "instagram.com" && !host.endsWith(".instagram.com")) return null
        val path = uri.path.orEmpty().split('/').filter(String::isNotEmpty)
        val name = path.getOrNull(1) ?: return null
        return when {
            path[0] == "s" -> SHARED.matchEntire(decode(name))?.let { InstagramLink.Highlight(it.groupValues[1], null) }
            path[0] != "stories" -> null
            name == "highlights" -> path.getOrNull(2)?.takeIf(NUMBER::matches)?.let { InstagramLink.Highlight(it, uri.fragment?.takeIf(NUMBER::matches)) }
            else -> name.takeIf(NAME::matches)?.let { InstagramLink.Story(it, path.getOrNull(2)?.takeIf(NUMBER::matches)) }
        }
    }

    private fun decode(text: String) = try {
        String(Base64.getUrlDecoder().decode(text.trimEnd('=').replace('+', '-').replace('/', '_')))
    } catch (_: IllegalArgumentException) { "" }

    fun isVideoServer(address: String): Boolean {
        val uri = try { URI(address) } catch (_: URISyntaxException) { return false }
        val host = uri.host?.lowercase() ?: return false
        return uri.scheme == "https" && (host.endsWith(".fbcdn.net") || host.endsWith(".cdninstagram.com"))
    }
}
