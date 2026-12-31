package saveit.core

import org.junit.Assert.*
import org.junit.Test

class InstagramTest {
    @Test fun `knows every form of story and highlight links`() {
        val highlight = InstagramLink.Highlight("18090946048123978", null)
        assertEquals(highlight, Instagram.parse("https://www.instagram.com/s/aGlnaGxpZ2h0OjE4MDkwOTQ2MDQ4MTIzOTc4?story_media_id=357_46&igsh=abc"))
        assertEquals(highlight, Instagram.parse("https://www.instagram.com/stories/highlights/18090946048123978/?hl=en"))
        assertEquals(highlight.copy(item = "21"), Instagram.parse(highlight.only("21")))
        assertEquals(InstagramLink.Story("some.one_1", null), Instagram.parse("https://instagram.com/stories/some.one_1"))
        val story = InstagramLink.Story("some.one_1", "357")
        assertEquals(story, Instagram.parse("https://www.instagram.com/stories/some.one_1/357?utm_source=ig_story_item_share&igsh=abc"))
        assertEquals(story, Instagram.parse(story.only("357")))
    }

    @Test fun `leaves everything else alone`() = listOf(
        "https://www.instagram.com/p/abc/", "https://www.instagram.com/reel/abc/", "https://www.instagram.com/someone/", "https://www.instagram.com/s/!!!",
        "https://www.instagram.com/s/aGVsbG8=", "https://www.instagram.com/stories/", "https://instagram.com.evil.net/stories/a/1", "https://www.facebook.com/stories/1/",
    ).forEach { assertNull(it, Instagram.parse(it)) }

    @Test fun `only the site's own servers count`() {
        assertTrue(Instagram.isVideoServer("https://instagram.ftlv19-2.fna.fbcdn.net/a.mp4?x=1"))
        assertFalse(Instagram.isVideoServer("https://fbcdn.net.evil.net/a.mp4"))
        assertFalse(Instagram.isVideoServer("http://a.fbcdn.net/a.mp4"))
    }
}
