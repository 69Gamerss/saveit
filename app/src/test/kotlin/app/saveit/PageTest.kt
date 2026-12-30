package app.saveit

import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import saveit.core.ListedVideo

/** Lines in the shape yt-dlp 2026.12.12 gives for real pages. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = android.app.Application::class)
class PageTest {
    private val post = "https://www.instagram.com/p/1/"
    private fun full(title: String, place: Int?) = """{"_type":"video","title":"$title","playlist_index":$place,"duration":61.2,"formats":[{"width":720,"height":1280,"vcodec":"h264"},{"width":null,"height":null,"vcodec":"none"}]}"""
    private fun link(address: String, title: String?, place: Int) = """{"_type":"url","url":"$address","title":${title?.let { "\"$it\"" }},"playlist_index":$place}"""

    @Test fun `one video is ready to pick`() {
        val found = Page.found(full("Clip", null) + "\n", post, 1)
        assertEquals(listOf(ListedVideo(post, "Clip")), found.videos)
        assertEquals(listOf(720), found.only!!.qualities)
        assertEquals(61, found.only!!.seconds)
    }

    @Test fun `videos behind one address keep their place and get different names`() {
        val found = Page.found(listOf(full("Clip", 1), full("Clip", 3), full("Other", 4)).joinToString("\n"), post, 1)
        assertEquals(listOf(ListedVideo(post, "Clip (1)", 1), ListedVideo(post, "Clip (3)", 3), ListedVideo(post, "Other", 4)), found.videos)
        assertNull(found.only)
        assertFalse(found.more)
    }

    @Test fun `entries with their own address use it, but only web addresses`() {
        val found = Page.found(listOf(link("https://a.com/1", "One", 1), link("--exec=x", "Bad", 2), link("file:///etc/hosts", "Bad", 3), link("https://a.com/4", null, 4)).joinToString("\n"), post, 1)
        assertEquals(listOf(ListedVideo("https://a.com/1", "One"), ListedVideo("https://a.com/4", "https://a.com/4")), found.videos)
    }

    @Test fun `full part means there may be more, an empty one ends the list`() {
        assertTrue(Page.found((1..50).joinToString("\n") { link("https://a.com/$it", "$it", it) }, post, 1).more)
        assertFalse(Page.found((51..70).joinToString("\n") { link("https://a.com/$it", "$it", it) }, post, 51).more)
        assertEquals(Found(emptyList(), null, false), Page.found("", post, 51))
    }

    @Test(expected = EngineException::class) fun `cut off answer is an error`() { Page.found("""{"title": """, post, 1) }
}
