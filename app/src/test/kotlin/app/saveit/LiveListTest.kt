package app.saveit

import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import saveit.core.Choice
import saveit.core.ListedVideo
import saveit.core.Pornhub
import saveit.core.PornhubLink

/** The app's own reader on the real site, with SAVEIT_LIVE=1. Prints numbers only and downloads nothing. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = android.app.Application::class)
class LiveListTest {
    @Before fun onlyWhenAsked() = assumeTrue(System.getenv("SAVEIT_LIVE") == "1")

    private fun parts(path: String) {
        val list = PornhubList(Pornhub.parse("https://www.pornhub.com/$path")!!, null)
        val all = mutableListOf<ListedVideo>()
        repeat(3) { list.more()?.let { page -> println("LIVE $path part ${it + 1}: ${page.videos.size}, new ${page.videos.count { v -> v !in all }}"); all += page.videos } }
        assertTrue(path, all.isNotEmpty())
    }

    @Test fun playlist() = parts("playlist/340178451")
    @Test fun model() = parts("model/zoe_ph")
    @Test fun moved() = parts("users/zoe_ph")
    @Test fun pornstar() = parts("pornstar/liz-vicious")
    @Test fun channel() = parts("channels/povd")
    @Test fun videos() {
        val list = PornhubList(Pornhub.parse("https://www.pornhub.com/playlist/340178451")!!, null).more()!!.videos.take(4)
        val out = java.io.File("build/live-media.txt").apply { parentFile!!.mkdirs(); writeText("") }
        for (it in list) {
            val video = PornhubVideo.read(Pornhub.parse(it.url) as PornhubLink.Video, null)
            println("LIVE video: ${video.details.qualities}, ${video.details.seconds} s, title ${video.details.title.isNotBlank()}, picture ${video.details.thumbnail != null}")
            out.appendText(listOf(Choice.Video(null), Choice.Video(480)).joinToString("") { c -> video.media(c).let { m -> "${m.lines} ${m.address}\n" } })
            assertTrue(video.details.qualities.isNotEmpty())
        }
    }

    @Test fun gif() {
        val visit = Visit(null)
        val link = Pornhub.parse("https://www.pornhub.com" + Regex("""/gif/\d+""").find(visit.page("https://www.pornhub.com/gifs"))!!.value) as PornhubLink.Gif
        val answer = visit.open(Pornhub.gifFile(link, visit.page(link.url))!!, referrer = link.url)
        println("LIVE gif: ${answer.responseCode} ${answer.contentType}")
        answer.disconnect()
        assertTrue(answer.contentType.startsWith("video/"))
    }
}
