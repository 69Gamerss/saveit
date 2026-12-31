package app.saveit

import java.io.IOException
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import saveit.core.Failure
import saveit.core.Instagram
import saveit.core.InstagramLink

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = android.app.Application::class)
class InstagramReelsTest {
    private fun video(id: Int) = """{"pk":"$id","video_duration":15.2,"original_width":720,"original_height":1280,"video_versions":[{"type":101,"url":"https:\/\/a.fbcdn.net\/$id.mp4"}],
        "image_versions2":{"candidates":[{"url":"https:\/\/a.fbcdn.net\/$id.jpg"}]}}"""
    private fun photo(id: Int) = """{"pk":"$id","video_versions":null,"image_versions2":{"candidates":[{"width":640,"url":"https:\/\/a.fbcdn.net\/small$id.jpg"},{"width":1080,"url":"https:\/\/a.fbcdn.net\/$id.webp?a=b.c"}]}}"""
    private fun reel(id: String, user: String, vararg items: String, title: String = "null") = """{"id":"$id","title":$title,"user":{"username":"$user"},"items":[${items.joinToString()}]}"""
    private fun page(vararg reels: String) = """<html><script type="application/json" data-sjs>{"x":1}</script>
        <script type="application/json" nonce="a" data-sjs>{"require":[[{"data":{"feed__connection":{"edges":[${reels.joinToString { """{"node":$it}""" }}]}}}]]}</script>"""

    private val asked = mutableListOf<String>()
    private var time = 0L
    private fun reels(cookies: String? = "sessionid=1", arrived: String? = null, answer: (String) -> String) =
        InstagramReels({ cookies }, { time }) { { address, _ -> asked += address; answer(address) to (arrived ?: address) } }
    private fun failure(block: () -> Unit) = assertThrows(EngineException::class.java) { block() }.also { assertEquals(it.failure, Failure.of(it.report)) }.failure

    @Test fun `lists everything in a highlight and reads it once for all downloads`() {
        val reels = reels { page(reel("highlight:9", "someone", video(1), photo(2), video(3), title = "\"Trip\"")) }
        val found = reels.found(InstagramLink.Highlight("9", null))
        assertEquals(listOf("someone Trip 1" to false, "someone Trip 2" to true, "someone Trip 3" to false), found.videos.map { it.title to it.photo })
        assertFalse(found.more)
        val video = reels.item(Instagram.parse(found.videos[2].url)!!)
        assertEquals("https://a.fbcdn.net/3.mp4", video.address)
        assertEquals(VideoDetails("someone Trip 3", "https://a.fbcdn.net/3.jpg", 15, listOf(720)), video.details)
        val photo = reels.item(Instagram.parse(found.videos[1].url)!!)
        assertEquals("https://a.fbcdn.net/2.webp?a=b.c", photo.address)
        assertEquals(VideoDetails("someone Trip 2", photo.address, null, emptyList(), photo = true), photo.details)
        assertEquals(1, asked.size)
        time += 11 * 60 * 1000
        reels.item(Instagram.parse(found.videos[1].url)!!)
        assertEquals(2, asked.size)
    }

    @Test fun `takes only the story that was asked for`() {
        val reels = reels { page(reel("7", "other", video(5)), reel("8", "Someone", video(1), video(2), photo(3))) }
        val found = reels.found(InstagramLink.Story("someone", "2"))
        assertEquals(listOf("https://www.instagram.com/stories/someone/2/"), found.videos.map { it.url })
        assertEquals("Someone story 2", found.only?.title)
        assertEquals(3, reels.found(InstagramLink.Story("someone", null)).videos.size)
        assertTrue(reels.found(InstagramLink.Story("someone", "3")).only!!.photo)
        assertEquals(Failure.GONE, failure { reels.found(InstagramLink.Story("someone", "4")) })
    }

    @Test fun `asks directly when the page is empty`() {
        val reels = reels { when {
            "web_profile_info" in it -> """{"data":{"user":{"id":"8"}}}"""
            "reels_media" in it -> """{"reels":{"8":${reel("8", "someone", video(1))}}}"""
            else -> "<html>"
        } }
        assertEquals(1, reels.found(InstagramLink.Story("someone", null)).videos.size)
        assertTrue(asked.last().endsWith("reel_ids=8"))
    }

    @Test fun `says why there is nothing`() {
        val story = InstagramLink.Story("someone", null)
        assertEquals(Failure.SIGN_IN, failure { reels(cookies = null) { "<html>" }.found(story) })
        assertEquals(Failure.SIGN_IN, failure { reels(arrived = "https://www.instagram.com/accounts/login/?next=x") { "<html>" }.found(story) })
        assertEquals(Failure.GONE, failure { reels { if ("reels_media" in it) """{"reels":{}}""" else """{"reel_ids_arr":["8"]}""" }.found(story) })
        assertEquals(Failure.SITE_CHANGED, failure { reels { if ("/api/" in it) throw IOException("Answer 500") else "<html>" }.found(story) })
        assertEquals(Failure.SITE_CHANGED, failure { reels { "<html>" }.found(story) })
    }

    @Test fun `addresses of other servers are ignored`() {
        val reels = reels { page(reel("highlight:9", "someone", video(1).replace("/a.fbcdn.net\\/1.mp4", "/evil.net\\/1.mp4"), photo(2).replace("a.fbcdn.net", "evil.net"))) }
        assertEquals(Failure.SITE_CHANGED, failure { reels.found(InstagramLink.Highlight("9", null)) })
    }

    @Test fun `live - a public highlight from its shared link`() {
        assumeTrue(System.getenv("SAVEIT_LIVE") == "1")
        val reels = InstagramReels({ null })
        val found = reels.found(Instagram.parse("https://www.instagram.com/s/aGlnaGxpZ2h0OjE4MDkwOTQ2MDQ4MTIzOTc4?igsh=abc")!!)
        assertTrue("${found.videos.size}", found.videos.size > 90)
        val video = reels.item(Instagram.parse(found.videos[3].url)!!)
        java.io.File("build/reel.txt").writeText("${video.details}\n${video.address}")
        val photo = reels.item(Instagram.parse(found.videos.first { it.photo }.url)!!)
        val file = InstagramReels.photo(photo, java.io.File("build/reel"), { false }) {}
        assertTrue("$file ${file.length()}", file.length() > 20_000)
    }
}
