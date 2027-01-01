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

    @Test fun `knows every form of post links`() {
        val post = InstagramLink.Post("BQ0eAlwhDrw", null)
        listOf("p/BQ0eAlwhDrw/?igsh=a", "reel/BQ0eAlwhDrw/", "reels/BQ0eAlwhDrw/", "tv/BQ0eAlwhDrw", "some.one/p/BQ0eAlwhDrw/liked_by/", "some.one/reel/BQ0eAlwhDrw/")
            .forEach { assertEquals(it, post, Instagram.parse("https://www.instagram.com/$it")) }
        assertEquals(post.copy(item = "7"), Instagram.parse(post.only("7")))
        assertEquals("1455920561485265648", post.number)
        assertEquals("1455920561485265648", post.copy(code = "BQ0eAlwhDrw" + "a".repeat(28)).number)
    }

    @Test fun `reads qualities from a manifest`() {
        val text = """<MPD><Period><AdaptationSet><Representation id="1" codecs="avc1.4d401e" mimeType="video/mp4" FBwidth="9" width="1080" height="1920" bandwidth="500"><BaseURL>https://a.fbcdn.net/1.mp4?a=1&amp;b=2</BaseURL></Representation>
            </AdaptationSet><AdaptationSet><Representation id="2" bandwidth="90" codecs="mp4a.40.5" mimeType="audio/mp4"><AudioChannelConfiguration/><BaseURL>https://a.fbcdn.net/2.mp4</BaseURL></Representation></AdaptationSet></Period></MPD>"""
        assertEquals(listOf(
            MediaFile("https://a.fbcdn.net/1.mp4?a=1&b=2", 1080, 1920, "avc1.4d401e", null, 500), MediaFile("https://a.fbcdn.net/2.mp4", null, null, null, "mp4a.40.5", 90),
        ), Manifest.files(text))
        assertEquals(emptyList<MediaFile>(), Manifest.files(""))
    }

    @Test fun `a shared profile leads to the stories of that person`() {
        listOf("some.one_1", "some.one_1/?igsh=abc&utm_source=qr").forEach { assertEquals(it, InstagramLink.Story("some.one_1", null), Instagram.stories("https://www.instagram.com/$it")) }
        listOf("", "explore/", "Explore", "direct/", "reels/", "p/", "some.one/reels/", "stories/some.one/", "a b").forEach { assertNull(it, Instagram.stories("https://www.instagram.com/$it")) }
        listOf("https://instagram.com.evil.net/someone", "https://www.facebook.com/someone", "not a link").forEach { assertNull(it, Instagram.stories(it)) }
    }

    @Test fun `leaves everything else alone`() = listOf(
        "https://www.instagram.com/reels/audio/123456/", "https://www.instagram.com/someone/", "https://www.instagram.com/someone/reels/", "https://www.instagram.com/explore/tags/reel/", "https://www.instagram.com/", "https://www.instagram.com/s/!!!",
        "https://www.instagram.com/s/aGVsbG8=", "https://www.instagram.com/stories/", "https://instagram.com.evil.net/stories/a/1", "https://www.facebook.com/stories/1/",
    ).forEach { assertNull(it, Instagram.parse(it)) }

    @Test fun `only the site's own servers count`() {
        assertTrue(Instagram.isMediaServer("https://instagram.ftlv19-2.fna.fbcdn.net/a.mp4?x=1"))
        assertFalse(Instagram.isMediaServer("https://fbcdn.net.evil.net/a.mp4"))
        assertFalse(Instagram.isMediaServer("http://a.fbcdn.net/a.mp4"))
    }
}
