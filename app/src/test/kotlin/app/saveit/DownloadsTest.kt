package app.saveit

import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import saveit.core.Choice
import saveit.core.Failure

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = android.app.Application::class)
class DownloadsTest {
    @get:Rule val folder = TemporaryFolder()
    private val item = Download("https://a.com/1", "One", Choice.Video(720), hidden = true)

    private fun downloads(opener: Opener = Opener { null }, fetcher: Fetcher) = Downloads(
        File(folder.root, "history.json"), File(folder.root, "work"), fetcher,
        { file, audio, hide -> "kept:${file.readText()}:$audio:$hide" }, CoroutineScope(SupervisorJob() + Dispatchers.Default),
        opener = opener,
    )
    private fun Downloads.settled() = runBlocking { withTimeout(10_000) { all.first { list -> list.none(Download::active) } } }

    @Test fun `finished download is kept, cleaned up and remembered`() {
        val downloads = downloads { _, into, _, progress -> into.mkdirs(); progress(0.5f); File(into, "a.mp4").apply { writeText("x") } }
        downloads.add(listOf(item))
        assertEquals("kept:x:Video(lines=720):true", downloads.settled().single().file)
        Thread.sleep(200)
        assertTrue(File(folder.root, "work").listFiles().isNullOrEmpty())
        val again = downloads { _, _, _, _ -> error("not called") }.all.value.single()
        assertEquals(Status.DONE to Choice.Video(720), again.status to again.choice)
        assertTrue(again.hidden)
    }

    @Test fun `a photo stays a photo after a restart, whatever was chosen for the videos`() {
        val downloads = downloads { _, into, _, _ -> into.mkdirs(); File(into, "a.jpg").apply { writeText("ok") } }
        downloads.add(listOf(item.copy(choice = Choice.Photo)))
        downloads.settled()
        Thread.sleep(200)
        assertEquals(Choice.Photo, downloads { _, _, _, _ -> error("not called") }.all.value.single().choice)
        assertEquals("image/jpeg", MediaSaver.type(File("a.jpg"), Choice.Photo))
        assertEquals("image/*", MediaSaver.any(Choice.Photo))
    }

    private val inside = listOf(Download("https://a.com/1#1", "One 1", Choice.Photo, true), Download("https://a.com/1#2", "One 2", Choice.Video(720), true))

    @Test fun `a link that holds several files makes room for them`() {
        val fetched = java.util.Collections.synchronizedList(mutableListOf<String>())
        val other = Download("https://a.com/2", "Two", Choice.Audio, false)
        val downloads = downloads({ if (it.url == item.url) ({ inside }) else null }) { it, into, _, _ -> fetched += it.url; into.mkdirs(); File(into, "a").apply { writeText("x") } }
        downloads.add(listOf(item, other))
        val done = downloads.settled()
        assertEquals(listOf("One 1", "One 2", "Two"), done.map { it.title })
        assertTrue(done.all { it.status == Status.DONE })
        assertEquals(setOf("https://a.com/1#1", "https://a.com/1#2", "https://a.com/2"), fetched.toSet())
    }

    @Test fun `a link that shows nothing inside is fetched itself`() {
        val downloads = downloads({ { emptyList() } }) { _, into, _, _ -> into.mkdirs(); File(into, "a").apply { writeText("x") } }
        downloads.add(listOf(item))
        assertEquals(item.id to Status.DONE, downloads.settled().single().let { it.id to it.status })
    }

    @Test fun `a link that cannot be opened says why, and can be tried again`() {
        var gone = true
        val downloads = downloads({ if (it.url == item.url) ({ if (gone) throw EngineException(Failure.GONE, "gone") else inside }) else null }) { _, into, _, _ -> into.mkdirs(); File(into, "a").apply { writeText("x") } }
        downloads.add(listOf(item))
        val failed = downloads.settled().single()
        assertEquals(Failure.GONE, failed.failure)
        gone = false
        downloads.retry(failed.id)
        assertEquals(listOf(Status.DONE, Status.DONE), downloads.settled().map { it.status })
    }

    @Test fun `cancelled while it opens, nothing of it is fetched`() {
        val open = java.util.concurrent.CountDownLatch(1)
        val downloads = downloads({ { open.await(); inside } }) { _, _, _, _ -> error("not called") }
        downloads.add(listOf(item))
        runBlocking { withTimeout(10_000) { downloads.all.first { it.single().status == Status.RUNNING } } }
        downloads.cancel(item.id)
        open.countDown()
        Thread.sleep(300)
        assertEquals(Status.CANCELLED, downloads.all.value.single().status)
    }

    @Test fun `failure keeps its reason and retry works`() {
        var broken = true
        val downloads = downloads { _, into, _, _ ->
            if (broken) throw EngineException(Failure.SIGN_IN, "log in")
            into.mkdirs(); File(into, "a.mp4").apply { writeText("ok") }
        }
        downloads.add(listOf(item))
        val failed = downloads.settled().single()
        assertEquals(Failure.SIGN_IN, failed.failure)
        broken = false
        downloads.retry(failed.id)
        val done = downloads.settled().single()
        assertEquals(Status.DONE, done.status)
        assertNull(done.failure)
    }

    @Test fun `cancelled download never becomes finished`() {
        val downloads = downloads { _, into, cancelled, _ ->
            while (!cancelled()) Thread.sleep(5)
            into.mkdirs(); File(into, "a.mp4").apply { writeText("late") }
        }
        downloads.add(listOf(item))
        runBlocking { withTimeout(10_000) { downloads.all.first { it.single().status == Status.RUNNING } } }
        downloads.cancel(item.id)
        Thread.sleep(300)
        assertEquals(Status.CANCELLED, downloads.all.value.single().status)
        assertNull(downloads.all.value.single().file)
    }

    private class Flip : Sealer {
        override fun seal(data: ByteArray) = data.map { (it.toInt() xor 90).toByte() }.toByteArray()
        override fun open(data: ByteArray) = seal(data)
    }

    @Test fun `cookies go only to their own site and are not stored readable`() {
        val context = RuntimeEnvironment.getApplication()
        val vault = CookieVault(context, Flip())
        vault.save(Site.INSTAGRAM, "sessionid=SECRET; csrftoken=b=c")
        assertFalse(File(context.noBackupFilesDir, "signins/INSTAGRAM").readText().contains("SECRET"))
        listOf("https://www.tiktok.com/x", "https://instagram.com.evil.net/p/1", "https://evil.net/instagram.com").forEach { assertNull(it, vault.export(it)) }
        val file = vault.export("https://www.instagram.com/p/1")!!
        assertEquals(".instagram.com\tTRUE\t/\tTRUE\t0\tsessionid\tSECRET", file.readLines()[1])
        assertEquals(".instagram.com\tTRUE\t/\tTRUE\t0\tcsrftoken\tb=c", file.readLines()[2])
        vault.deleteLeftovers()
        assertFalse(file.exists())
        vault.forget(Site.INSTAGRAM)
        assertNull(vault.export("https://www.instagram.com/p/1"))
    }
}
