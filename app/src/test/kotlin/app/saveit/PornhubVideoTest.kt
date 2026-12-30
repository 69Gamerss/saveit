package app.saveit

import java.io.IOException
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import saveit.core.Choice
import saveit.core.Failure

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = android.app.Application::class)
class PornhubVideoTest {
    private val more = "https://www.pornhub.com/video/get_media?s=1"
    private fun stream(lines: Int, host: String = "ev-h.phncdn.com") = """{"format":"hls","quality":"$lines","videoUrl":"https:\/\/$host\/$lines\/master.m3u8"}"""
    private fun page(vararg media: String) = """<meta name="twitter:title" content="One &amp; two">
        <script>var flashvars_12 = {"video_duration":61,"image_url":"https:\/\/pix.phncdn.com\/a.jpg","note":"a };","mediaDefinitions":[${media.joinToString()}]}; var x = {};</script>"""
    private val link = """{"format":"mp4","quality":[],"videoUrl":"${more.replace("/", "\\/")}"}"""
    private fun failure(html: String) = assertThrows(EngineException::class.java) { PornhubVideo.read(html) { "" } }.failure

    @Test fun `page gives title, length and every quality`() {
        val asked = mutableListOf<String>()
        val video = PornhubVideo.read(page(stream(240), stream(1080), link)) { asked += it; """[{"quality":"2160","videoUrl":"https://ev.phncdn.com/2160.mp4"},{"quality":"1080","videoUrl":"https://ev.phncdn.com/1080.mp4"}]""" }
        assertEquals(VideoDetails("One & two", "https://pix.phncdn.com/a.jpg", 61, listOf(2160, 1080, 240)), video.details)
        assertEquals(listOf(more), asked)
        assertEquals(2160, video.media(Choice.Video(null)).lines)
        assertEquals("https://ev-h.phncdn.com/1080/master.m3u8", video.media(Choice.Video(1080)).address)
        assertEquals(240, video.media(Choice.Video(720)).lines)
        assertEquals(240, video.media(Choice.Video(144)).lines)
        assertEquals(240, video.media(Choice.Audio).lines)
    }

    @Test fun `streams still work when the extra address fails`() =
        assertEquals(listOf(720), PornhubVideo.read(page(stream(720), link)) { throw IOException("no") }.details.qualities)

    @Test fun `addresses of other servers are ignored`() =
        assertEquals(listOf(240), PornhubVideo.read(page(stream(720, "evil.net"), stream(480, "phncdn.com.evil.net"), stream(240))) { "" }.details.qualities)

    @Test fun `page without a video says why`() {
        assertEquals(Failure.GONE, failure("""<div class="removed"><h2>Video has been removed</h2></div>"""))
        assertEquals(Failure.BLOCKED, failure("""<div class="geoBlocked">"""))
        assertEquals(Failure.SIGN_IN, failure("""<div id="lockedPlayer">"""))
        assertEquals(Failure.SITE_CHANGED, failure("<html>"))
        assertEquals(Failure.SITE_CHANGED, failure(page()))
    }
}
