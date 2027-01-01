package saveit.core

import java.math.BigInteger
import java.net.URI
import java.net.URISyntaxException
import java.util.Base64

/** @property item number of one photo or video, null for all of them */
sealed interface InstagramLink {
    val item: String?
    /** The site's page for it. */
    val page: String
    /** Same for every item of one story, highlight or post. */
    val whole: String
    fun only(item: String): String

    data class Story(val user: String, override val item: String?) : InstagramLink {
        override val whole get() = "https://www.instagram.com/stories/$user/"
        override val page get() = whole + (item?.let { "$it/" } ?: "")
        override fun only(item: String) = "$whole$item/"
    }

    data class Highlight(val id: String, override val item: String?) : InstagramLink {
        override val whole get() = "https://www.instagram.com/stories/highlights/$id/"
        override val page get() = whole
        // The site has no address for one item of a highlight or post, so this form is our own.
        override fun only(item: String) = "$whole#$item"
    }

    data class Post(val code: String, override val item: String?) : InstagramLink {
        override val whole get() = "https://www.instagram.com/p/$code/"
        override val page get() = whole
        override fun only(item: String) = "$whole#$item"
        /** The code is this number, written with 64 different signs. Codes of private posts have 28 more behind it. */
        val number: String get() = (if (code.length > 28) code.dropLast(28) else code)
            .fold(BigInteger.ZERO) { sum, sign -> sum * BigInteger.valueOf(64) + BigInteger.valueOf(SIGNS.indexOf(sign).toLong()) }.toString()
    }

    private companion object { const val SIGNS = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-_" }
}

/** Understands addresses of Instagram stories, highlights and posts. */
object Instagram {
    private val NUMBER = Regex("""\d{1,30}""")
    private val NAME = Regex("""[\w.]{1,40}""")
    private val CODE = Regex("""[A-Za-z0-9_-]{5,60}""")
    private val POSTS = setOf("p", "reel", "reels", "tv")
    private val SHARED = Regex("""highlight:(\d{1,30})""")
    private val NOT_PEOPLE = POSTS + setOf("about", "accounts", "api", "developer", "direct", "explore", "graphql", "legal", "popular", "s", "stories", "web")

    fun parse(link: String): InstagramLink? {
        val uri = try { URI(link) } catch (_: URISyntaxException) { return null }
        if (!isSite(link)) return null
        val path = uri.path.orEmpty().split('/').filter(String::isNotEmpty)
        val name = path.getOrNull(1) ?: return null
        val item = uri.fragment?.takeIf(NUMBER::matches)
        return when {
            path[0] == "s" -> SHARED.matchEntire(decode(name))?.let { InstagramLink.Highlight(it.groupValues[1], null) }
            path[0] == "stories" && name == "highlights" -> path.getOrNull(2)?.takeIf(NUMBER::matches)?.let { InstagramLink.Highlight(it, item) }
            path[0] == "stories" -> name.takeIf(NAME::matches)?.let { InstagramLink.Story(it, path.getOrNull(2)?.takeIf(NUMBER::matches)) }
            path[0] in POSTS -> post(name, item)
            // The site also puts the owner in front.
            name in POSTS -> path.getOrNull(2)?.let { post(it, item) }
            else -> null
        }
    }

    /** Stories can often not be shared, but the person can. Apart from [parse], since a profile is more than its stories. */
    fun stories(profile: String): InstagramLink.Story? {
        if (!isSite(profile)) return null
        val name = URI(profile).path.orEmpty().split('/').filter(String::isNotEmpty).singleOrNull() ?: return null
        return name.takeIf { NAME.matches(it) && it.lowercase() !in NOT_PEOPLE }?.let { InstagramLink.Story(it, null) }
    }

    // "reels/audio" is a page about a song.
    private fun post(code: String, item: String?) = code.takeIf { CODE.matches(it) && it != "audio" }?.let { InstagramLink.Post(it, item) }

    private fun decode(text: String) = try {
        String(Base64.getUrlDecoder().decode(text.trimEnd('=').replace('+', '-').replace('/', '_')))
    } catch (_: IllegalArgumentException) { "" }

    fun isSite(address: String) = host(address)?.let { it == "instagram.com" || it.endsWith(".instagram.com") } == true
    fun isMediaServer(address: String) = host(address)?.let { it.endsWith(".fbcdn.net") || it.endsWith(".cdninstagram.com") } == true && address.startsWith("https://")

    private fun host(address: String) = try { URI(address).host?.lowercase() } catch (_: URISyntaxException) { null }
}
