package app.saveit

import org.junit.Assert.*
import org.junit.Rule
import org.robolectric.RuntimeEnvironment
import kotlinx.coroutines.Dispatchers
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import saveit.core.Choice
import saveit.core.Failure
import saveit.core.ListPage
import saveit.core.ListedVideo

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = android.app.Application::class)
class MainViewModelTest {
    @get:Rule val folder = TemporaryFolder()
    @org.junit.After fun finish() = finishQueues()
    private val backend = FakeBackend()
    private val model by lazy { model(backend, folder.root) }
    private fun videos(vararg ids: String) = ids.map { ListedVideo("https://www.pornhub.com/view_video.php?viewkey=$it", it) }

    @Test fun `shared text opens the sheet, text without link explains`() {
        model.open("nothing here"); assertTrue(model.noLink); assertNull(model.sheet)
        model.open("Watch https://www.tiktok.com/@a/video/1 now")
        assertFalse(model.noLink)
        assertEquals(listOf("https://www.tiktok.com/@a/video/1"), backend.asked)
        assertTrue(model.sheet is Sheet.Pick)
    }

    @Test fun `pornhub links reach the engine in the form it reads, gifs do not`() {
        model.open("https://de.pornhub.com/shorties/abc1")
        assertEquals(listOf("https://www.pornhub.com/view_video.php?viewkey=abc1"), backend.asked)
        model.open("https://www.pornhub.com/gif/55")
        assertEquals(1, backend.asked.size)
        assertFalse((model.sheet as Sheet.Pick).audio)
    }

    @Test fun `long list loads on, survives a failure and drops repeats`() {
        backend.pages.addAll(listOf({ ListPage(videos("a", "b"), "next") }, offline, { ListPage(videos("b", "c"), null) }))
        model.open("https://www.pornhub.com/playlist/7")
        model.loadMore()
        assertEquals(Failure.NO_INTERNET, (model.sheet as Sheet.PickMany).failure)
        assertEquals(2, (model.sheet as Sheet.PickMany).videos.size)
        model.loadMore()
        val sheet = model.sheet as Sheet.PickMany
        assertEquals(videos("a", "b", "c"), sheet.videos)
        assertFalse(sheet.more)
        model.download(sheet.videos.take(2), Choice.Video(720), hidden = true)
        assertNull(model.sheet)
        assertEquals(2, model.downloads.all.value.size)
    }

    @Test fun `page with several videos becomes a list, and each keeps its place`() {
        backend.found = { url, from -> if (from == 1) Found((1..50).map { ListedVideo(url, "Clip ($it)", it) }, null, true) else Found(listOf(ListedVideo(url, "Clip (51)", 51)), null, false) }
        model.open("https://example.com/news")
        assertEquals(50, (model.sheet as Sheet.PickMany).videos.size)
        model.loadMore()
        val sheet = model.sheet as Sheet.PickMany
        assertEquals(51, sheet.videos.size)
        assertFalse(sheet.more)
        model.download(sheet.videos.takeLast(2), Choice.Video(null), hidden = false)
        assertEquals(listOf(50, 51), model.downloads.all.value.map { it.part })
    }

    @Test fun `photos are saved as photos next to videos`() {
        backend.found = { url, _ -> Found(listOf(ListedVideo("$url#1", "A"), ListedVideo("$url#2", "B", photo = true)), null, false) }
        model.open("https://www.instagram.com/stories/highlights/9/")
        model.download((model.sheet as Sheet.PickMany).videos, Choice.Audio, hidden = false)
        assertEquals(listOf(Choice.Audio, Choice.Photo), model.downloads.all.value.map { it.choice })
    }

    @Test fun `while browsing, the story on screen is ticked among the others`() {
        val all = listOf("1", "2").map { ListedVideo("https://www.instagram.com/stories/someone/$it/", it) }
        backend.found = { _, _ -> Found(all, null, false) }
        val browsing = MainViewModel(model.downloads, backend, RuntimeEnvironment.getApplication().getSharedPreferences("s", 0), Dispatchers.Unconfined, browsing = true)
        browsing.read("https://www.instagram.com/stories/someone/2/")
        assertEquals(setOf(all[1].key), (browsing.sheet as Sheet.PickMany).picked)
        model.open("https://www.instagram.com/stories/someone/2/")
        assertEquals(emptySet<String>(), (model.sheet as Sheet.PickMany).picked)
    }

    @Test fun `page with one embedded video opens that video`() {
        backend.found = { _, _ -> Found(listOf(ListedVideo("https://player.example.com/7", "B")), null, false) }
        model.open("https://example.com/news")
        assertEquals("https://player.example.com/7", (model.sheet as Sheet.Pick).url)
        assertEquals(listOf("https://player.example.com/7"), backend.asked)
    }

    @Test fun `failure keeps its reason`() {
        backend.details = { throw EngineException(Failure.SIGN_IN, "log in") }
        model.open("https://www.instagram.com/p/1/")
        assertEquals(Failure.SIGN_IN, (model.sheet as Sheet.Failed).failure)
    }

    @Test fun `failed download explains itself and is retried in place`() {
        val item = Download("https://www.instagram.com/p/1/", "A", Choice.Video(null), hidden = false, status = Status.FAILED, failure = Failure.SIGN_IN)
        model.downloads.add(listOf(item))
        model.explain(item)
        assertEquals(Failure.SIGN_IN, (model.sheet as Sheet.Failed).failure)
        model.again(model.sheet as Sheet.Failed)
        assertNull(model.sheet)
        assertTrue(backend.asked.isEmpty())
        assertEquals(1, model.downloads.all.value.size)
    }

    @Test fun `public report names no video`() {
        val report = MainViewModel.publicReport("https://www.facebook.com/secretname/videos/99", "ERROR: [facebook] 99887: Cannot parse data; see https://github.com/x?q=99887", "2026.12.12")
        assertFalse(report.contains("99887") || report.contains("secretname"))
        assertTrue(report.contains("Site: facebook.com") && report.contains("Reader: facebook") && report.contains("Cannot parse data"))
        val raw = "ERROR: [some-site] secretid: Private title by secretname; HTTP Error 403: Forbidden secretname.example.com/secretid"
        val other = MainViewModel.publicReport("https://secretname.example.com/secretid?u=secretname", raw, null)
        assertFalse(other, other.contains("secret") || other.contains("Private"))
        assertTrue(other.contains("Answer: 403"))
    }

    @Test fun `only hidden files are deleted with their entry`() {
        val done = Download("https://a.com", "A", Choice.Video(null), hidden = false, status = Status.DONE, file = "content://x/1")
        model.remove(done); assertTrue(backend.deleted.isEmpty())
        model.remove(done.copy(hidden = true)); assertEquals(1, backend.deleted.size)
    }
}
