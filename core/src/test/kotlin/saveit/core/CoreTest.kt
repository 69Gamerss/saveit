package saveit.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CoreTest {
    private fun video(id: String) = PornhubLink.Video("https://www.pornhub.com/view_video.php?viewkey=$id")

    @Test fun `finds the link inside shared text`() {
        assertEquals("https://vm.tiktok.com/ZM1/", Links.find("Look at this! https://vm.tiktok.com/ZM1/ via TikTok"))
        assertEquals("https://a.com/x", Links.find("(https://a.com/x)."))
        assertNull(Links.find("no link"))
    }

    @Test fun `every kind of video address becomes one address`() {
        listOf(
            "https://www.pornhub.com/view_video.php?viewkey=ph1a2b", "http://fr.pornhub.com/view_video.php?viewkey=ph1a2b&t=3",
            "https://pornhub.org/video/show?viewkey=ph1a2b", "https://www.pornhub.net/embed/ph1a2b",
            "https://m.pornhub.com/shorties/ph1a2b", "https://www.pornhub.com/shorties?viewkey=ph1a2b",
            "https://www.thumbzilla.com/video/ph1a2b/some-title",
        ).forEach { assertEquals(it, video("ph1a2b"), Pornhub.parse(it)) }
    }

    @Test fun `lists and gifs`() {
        assertEquals(PornhubLink.Gif("55", "https://www.pornhub.com/gif/55"), Pornhub.parse("https://de.pornhub.com/gif/55"))
        assertEquals(PornhubLink.Playlist("77", "https://www.pornhub.com/playlist/77"), Pornhub.parse("https://pornhub.com/playlist/77?x=1"))
        listOf("model", "pornstar", "users", "channels").forEach {
            assertEquals(PornhubLink.Profile("https://www.pornhub.com/$it/a-b/videos"), Pornhub.parse("https://www.pornhub.com/$it/a-b"))
        }
    }

    @Test fun `lookalike sites are not Pornhub`() {
        listOf(
            "https://pornhub.com.evil.net/playlist/1", "https://evilpornhub.com/playlist/1", "https://pornhub.com@evil.net/gif/1",
            "https://evil.net/?viewkey=ph1", "https://www.pornhub.com/", "https://www.pornhub.com/view_video.php?viewkey=../x",
        ).forEach { assertNull(it, Pornhub.parse(it)) }
    }

    private fun item(id: String, title: String) = """<li class="x" data-video-vkey="$id"><a href="/v" title="$title"><img></a></li>"""

    @Test fun `playlist without recommended videos, with next part`() {
        val link = Pornhub.parse("https://www.pornhub.com/playlist/7") as PornhubLink.Playlist
        val html = """${item("top", "Ad")}<ul id="videoPlaylist">${item("a1", "Tom &amp; J&#039;s")}${item("b2", "Two")}${item("a1", "Again")}</ul>
            ${item("rec", "Recommended")}<script>var itemsCount = 90; "/playlist/viewChunked?id=7&token=AbC-1.x"</script>"""
        val page = Pornhub.playlistPage(link, html, 1)
        assertEquals(listOf("Tom & J's", "Two"), page.videos.map(ListedVideo::title))
        assertEquals("https://www.pornhub.com/view_video.php?viewkey=a1", page.videos[0].url)
        assertEquals("https://www.pornhub.com/playlist/viewChunked?id=7&token=AbC-1.x&page=2", page.next)
        val last = Pornhub.playlistPage(link, item("c3", "Three"), 3, first = html)
        assertEquals(listOf("Three"), last.videos.map(ListedVideo::title))
        assertNull(last.next)
    }

    @Test fun `profile takes the uploads, not menus or empty lists`() {
        val link = Pornhub.parse("https://www.pornhub.com/pornstar/x") as PornhubLink.Profile
        val html = """<html><ul id="recommMenuSection">${item("no", "Menu")}</ul><ul id="mostRecentVideosSection"></ul>
            <ul id="uploadedVideosSection">${item("yes", "Mine")}</ul><a href="/x?page=2">"""
        assertEquals(ListPage(listOf(ListedVideo("https://www.pornhub.com/view_video.php?viewkey=yes", "Mine")), "${link.url}?page=2"), Pornhub.profilePage(link, html, 1))
        assertEquals(emptyList<ListedVideo>(), Pornhub.profilePage(link, "<html>${item("no", "Menu")}", 1).videos)
    }

    @Test fun `gif file is the asked one`() {
        val html = """data-mp4="https://el.phncdn.com/pics/gifs/000/000/056/56a.mp4" x="https://el.phncdn.com/pics/gifs/000/000/055/55a.mp4?a=1&amp;b=2""""
        assertEquals("https://el.phncdn.com/pics/gifs/000/000/055/55a.mp4?a=1&b=2", Pornhub.gifFile(PornhubLink.Gif("55", ""), html))
        assertNull(Pornhub.gifFile(PornhubLink.Gif("5", ""), html))
    }

    @Test fun `quality is the shorter side`() {
        assertEquals(listOf(1080, 720, 480, 240), Formats.qualities(listOf(Format(1078, 1918), Format(1280, 720), Format(478, 852), Format(426, 240), Format(null, null))))
        assertEquals("res:720,vcodec:h264,acodec:aac", Formats.options(Choice.Video(720))[3])
    }

    // Answers of yt-dlp 2026.10.26 and 2026.12.12.
    @Test fun `reasons for failures`() {
        mapOf(
            "ERROR: [Instagram] BkfuX9UB-eK: Instagram sent an empty media response. Check if this post is accessible in your browser without being logged-in." to Failure.SIGN_IN,
            "ERROR: [facebook] 3676516585958356: Cannot parse data; please report this issue on  https://github.com/yt-dlp/yt-dlp/issues?q=" to Failure.SITE_CHANGED,
            "ERROR: [TikTok] 6748451240264420610: Your IP address is blocked from accessing this post" to Failure.BLOCKED,
            "ERROR: [PornHub] ph5af5fef7c2aa7: PornHub said: This video has been disabled" to Failure.GONE,
            "ERROR: [PornHub] ph557bbb6676d2d: Unable to download webpage: HTTP Error 410: Gone" to Failure.GONE,
            "ERROR: [PornHub] ph56fd731fce6b7: Redirection detected; the video may be deleted or require login" to Failure.SIGN_IN,
            "ERROR: unable to write data: [Errno 28] No space left on device" to Failure.NO_SPACE,
            "Traceback" to Failure.UNKNOWN,
        ).forEach { (text, reason) -> assertEquals(text, reason, Failure.of(text)) }
    }

    @Test fun `titles become safe file names`() {
        assertEquals("a b c", Formats.fileName("../a/b\\ c\n".removePrefix("..")))
        assertEquals("Video", Formats.fileName("///"))
        assertEquals("100% sure", Formats.fileName("100% sure?"))
        assertTrue(Formats.fileName("\uD83D\uDE00".repeat(80)).let { it.toByteArray().size == 120 && it.length == 60 })
    }
}
