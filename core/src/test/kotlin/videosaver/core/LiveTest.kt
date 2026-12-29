package videosaver.core

import java.net.HttpURLConnection
import java.net.URI
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test

/** Asks the real site. Prints numbers only. */
class LiveTest {
    @Before fun onlyWhenAsked() = assumeTrue(System.getProperty("live") == "true")

    private val home = "https://www.pornhub.com"
    private fun open(url: String) = (URI(url).toURL().openConnection() as HttpURLConnection).apply {
        connectTimeout = 10_000; readTimeout = 15_000
        setRequestProperty("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/143.0.0.0 Safari/537.36")
    }
    private var cookies = ""
    private var arrived = ""
    private fun page(url: String): String {
        val answer = open(url).apply { if (cookies.isNotEmpty()) setRequestProperty("Cookie", cookies) }
        return answer.inputStream.use { it.readBytes().decodeToString() }.also {
            arrived = answer.url.toString()
            val new = answer.headerFields.filterKeys { it.equals("Set-Cookie", ignoreCase = true) }.values.flatten()
            if (new.isNotEmpty()) cookies = new.joinToString("; ") { c -> c.substringBefore(';') }
        }
    }

    @Test fun playlist() {
        val link = Pornhub.parse("$home/playlist/340178451") as PornhubLink.Playlist
        val html = page(link.url)
        val one = Pornhub.playlistPage(link, html, 1)
        println("playlist part 1: ${one.videos.size}, more: ${one.next != null}")
        assertTrue(one.videos.isNotEmpty())
        one.next?.let { next ->
            val two = Pornhub.playlistPage(link, page(next), 2, first = html)
            println("playlist part 2: ${two.videos.size}, repeated: ${two.videos.count { it in one.videos }}")
            assertTrue(two.videos.isNotEmpty() && two.videos.none { it in one.videos })
        }
    }

    @Test fun profiles() = listOf("model/zoe_ph", "pornstar/liz-vicious", "channels/povd", "users/zoe_ph").forEach {
        var link = Pornhub.parse("$home/$it") as PornhubLink.Profile
        var html = page(link.url)
        val moved = Pornhub.parse(arrived) as PornhubLink.Profile
        if (moved != link) { link = moved; html = page(link.url) }
        val one = Pornhub.profilePage(link, html, 1)
        println("$it: ${one.videos.size}, more: ${one.next != null}, named: ${one.videos.count { v -> !v.url.endsWith("=" + v.title) }}")
        assertTrue(it, one.videos.isNotEmpty())
    }

    @Test fun gif() {
        val link = Pornhub.parse(home + Regex("""/gif/\d+""").find(page("$home/gifs"))!!.value) as PornhubLink.Gif
        val file = Pornhub.gifFile(link, page(link.url))
        val answer = open(file!!).apply { requestMethod = "HEAD"; setRequestProperty("Referer", link.url) }
        println("gif: ${answer.responseCode} ${answer.contentType} ${answer.contentLengthLong} bytes")
        assertTrue(answer.responseCode == 200 && answer.contentType.startsWith("video/"))
    }
}
