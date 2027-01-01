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
import saveit.core.MediaFile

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
    private val pauses = mutableListOf<Long>()
    private fun reels(cookies: String? = "sessionid=1", arrived: String? = null, answer: (String) -> String) =
        InstagramReels({ cookies }, { time }, { pauses += it }) { { address, _ -> asked += address; answer(address) to (arrived ?: address) } }
    private fun failure(block: () -> Unit) = assertThrows(EngineException::class.java) { block() }.also { assertEquals(it.failure, Failure.of(it.report)) }.failure

    @Test fun `lists everything in a highlight and reads it once for all downloads`() {
        val reels = reels { page(reel("highlight:9", "someone", video(1), photo(2), video(3), title = "\"Trip\"")) }
        val found = reels.found(InstagramLink.Highlight("9", null))
        assertEquals(listOf("someone Trip 1" to false, "someone Trip 2" to true, "someone Trip 3" to false), found.videos.map { it.title to it.photo })
        assertFalse(found.more)
        val video = reels.item(Instagram.parse(found.videos[2].url)!!)
        assertEquals(listOf(MediaFile("https://a.fbcdn.net/3.mp4", 720, 1280, "avc1", "mp4a.40.2")), video.files)
        assertEquals(VideoDetails("someone Trip 3", "https://a.fbcdn.net/3.jpg", 15, listOf(720)), video.details)
        val photo = reels.item(Instagram.parse(found.videos[1].url)!!)
        assertEquals("https://a.fbcdn.net/2.webp?a=b.c", photo.files.single().url)
        assertEquals(VideoDetails("someone Trip 2", "https://a.fbcdn.net/small2.jpg", null, emptyList(), photo = true), photo.details)
        assertEquals(1, asked.size)
        time += 11 * 60 * 1000
        reels.item(Instagram.parse(found.videos[1].url)!!)
        assertEquals(2, asked.size)
    }

    @Test fun `leaves time between two visits`() {
        val reels = reels { page("""{"code":"${it.trimEnd('/').takeLast(5)}","pk":"9",${photo(1).drop(1)}""") }
        reels.found(InstagramLink.Post("AAAAA", null))
        reels.found(InstagramLink.Post("AAAAA", null))
        assertEquals(emptyList<Long>(), pauses)
        time += 400
        reels.found(InstagramLink.Post("BBBBB", null))
        time += 5000
        reels.found(InstagramLink.Post("CCCCC", null))
        assertEquals(listOf(1100L), pauses)
        assertEquals(3, asked.size)
    }

    @Test fun `takes only the story that was asked for`() {
        val reels = reels { page(reel("7", "other", video(5)), reel("8", "Someone", video(1), video(2), photo(3))) }
        val found = reels.found(InstagramLink.Story("someone", "2"))
        assertEquals(listOf("https://www.instagram.com/stories/someone/2/"), found.videos.map { it.url })
        assertEquals("Someone story 2", found.only?.title)
        assertEquals(3, reels.found(InstagramLink.Story("someone", null)).videos.size)
        assertTrue(reels.found(InstagramLink.Story("someone", "3")).only!!.photo)
        assertEquals(3, reels.found(InstagramLink.Story("someone", "2"), whole = true).videos.size)
        assertEquals(Failure.GONE, failure { reels.found(InstagramLink.Story("someone", "4")) })
    }

    @Test fun `reads every photo and video of a post, and no other post`() {
        fun manifest(host: String) = "<Representation mimeType='video/mp4' codecs='avc1' width='1080' height='1920'><BaseURL>https://$host/v.mp4</BaseURL></Representation><Representation mimeType='audio/mp4' codecs='mp4a'><BaseURL>https://a.fbcdn.net/s.mp4</BaseURL></Representation>".replace("'", "\\\"")
        fun sharp(id: Int, host: String) = video(id).replaceFirst("{", """{"media_type":2,"video_dash_manifest":"${manifest(host)}",""")
        val post = """{"code":"ABCDE","pk":"9","user":{"username":"someone"},"caption":{"text":"Two days\nmore"},"carousel_media":[${sharp(1, "a.fbcdn.net")},${photo(2)},${sharp(3, "evil.net")},{"pk":"4","media_type":2}]}"""
        val reels = reels { page(photo(8).replaceFirst("{", """{"code":"OTHER","""), """{"code":"ABCDE","pk":"9"}""", post) }
        val found = reels.found(InstagramLink.Post("ABCDE", null)).videos
        assertEquals(listOf("someone Two days 1" to false, "someone Two days 2" to true, "someone Two days 3" to false), found.map { it.title to it.photo })
        val item = reels.item(Instagram.parse(found[0].url)!!)
        assertEquals(listOf("https://a.fbcdn.net/v.mp4" to 1080, "https://a.fbcdn.net/s.mp4" to null), item.files.map { it.url to it.width })
        assertEquals(listOf(1080), item.details.qualities)
        assertEquals("https://a.fbcdn.net/3.mp4", reels.item(Instagram.parse(found[2].url)!!).files.single().url)
        assertEquals(1, asked.size)
    }

    @Test fun `a silent video offers no sound`() {
        val reels = reels { page(reel("highlight:9", "someone", video(1).replaceFirst("{", """{"has_audio":false,"video_dash_manifest":"<Representation mimeType='video/mp4' codecs='avc1' width='1080' height='1920'><BaseURL>https://a.fbcdn.net/v.mp4</BaseURL></Representation>",""".replace("'", "\\\"")))) }
        val item = reels.item(InstagramLink.Highlight("9", null))
        assertTrue(item.details.silent)
        assertEquals(listOf("https://a.fbcdn.net/v.mp4" to null), item.files.map { it.url to it.audio })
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
        assertEquals(Failure.SIGN_IN, failure { reels { if ("/api/" in it) throw IOException("Answer 401") else "<html>" }.found(InstagramLink.Post("ABCDE", null)) })
        assertTrue(asked.last().endsWith("/media/${InstagramLink.Post("ABCDE", null).number}/info/"))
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
        java.io.File("build/reel-highlight.json").writeText(video.forEngine())
        assertTrue(Visit(null, site = Site.INSTAGRAM).open(found.videos[0].thumbnail!!, BrowseActivity.HOME).inputStream.use { it.readBytes() }.size > 1000)
        val photo = reels.item(Instagram.parse(found.videos.first { it.photo }.url)!!)
        val file = InstagramReels.photo(photo, java.io.File("build/reel"), { false }) {}
        assertTrue("$file ${file.length()}", file.length() > 20_000)
    }

    @Test fun `live - public posts`() {
        assumeTrue(System.getenv("SAVEIT_LIVE") == "1")
        val reels = InstagramReels({ null })
        assertEquals(3, reels.found(Instagram.parse("https://www.instagram.com/p/BQ0eAlwhDrw/")!!).videos.size)
        val reel = reels.item(Instagram.parse("https://www.instagram.com/reel/Chunk8-jurw/")!!)
        assertTrue("${reel.details}", reel.details.qualities.isNotEmpty())
        java.io.File("build/reel-post.json").writeText(reel.forEngine())
    }
}
