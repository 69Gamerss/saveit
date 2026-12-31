package app.saveit

import android.content.Context
import android.net.Uri
import java.io.File
import java.io.IOException
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.robolectric.RuntimeEnvironment
import saveit.core.ListPage
import saveit.core.ListedVideo
import saveit.core.PornhubLink

class FakeBackend : Backend {
    var details: (String) -> VideoDetails = { VideoDetails("A walk along the harbour at sunset", null, 61, listOf(1080, 720, 480, 240)) }
    var pages = ArrayDeque<() -> ListPage?>()
    var engine: () -> String? = { null }
    val asked = mutableListOf<String>()
    val deleted = mutableListOf<Uri>()
    var signed = mutableSetOf<Site>()
    override fun details(url: String): VideoDetails { asked += url; return details.invoke(url) }
    var found: ((String, Int) -> Found)? = null
    override fun look(url: String, from: Int, whole: Boolean) = found?.invoke(url, from) ?: Found(listOf(ListedVideo(url, "A")), details(url), false)
    override fun list(link: PornhubLink): () -> ListPage? = { pages.removeFirst()() }
    override fun engineVersion() = "2026.12.12"
    override fun updateEngine() = engine()
    override fun signedIn(site: Site) = site in signed
    override fun forget(site: Site) { signed -= site }
    override fun delete(file: Uri) { deleted += file }
}

private val queues = mutableListOf<Pair<Downloads, Job>>()

/** The queue works on its own threads and saves at the end. Call this before its folder is deleted. */
fun finishQueues() = runBlocking {
    queues.forEach { (downloads, job) ->
        // Some tests replace the shown list, so stop the work and not only what is shown.
        stopped.set(true)
        downloads.all.value.filter(Download::active).forEach { downloads.cancel(it.id) }
        withTimeout(10_000) { job.children.forEach { it.join() } }
    }
    queues.clear()
    stopped.set(false)
}
private val stopped = AtomicBoolean()

fun model(backend: FakeBackend = FakeBackend(), folder: File, items: List<Download> = emptyList()): MainViewModel {
    val history = File(folder, "h.json")
    val job = SupervisorJob()
    val downloads = Downloads(history, File(folder, "w"), { item, into, cancelled, progress ->
        items.find { it.id == item.id }?.let { wanted ->
            progress(wanted.progress)
            wanted.failure?.let { throw EngineException(it, "report") }
            while (wanted.status == Status.RUNNING && !cancelled() && !stopped.get()) Thread.sleep(10)
        }
        into.mkdirs(); File(into, "a.mp4").apply { writeText("x") }
    }, { _, _, _ -> "content://x/1" }, CoroutineScope(job + Dispatchers.Default))
    queues += downloads to job
    if (items.isNotEmpty()) downloads.add(items)
    return MainViewModel(downloads, backend, RuntimeEnvironment.getApplication().getSharedPreferences("s", Context.MODE_PRIVATE), Dispatchers.Unconfined as CoroutineDispatcher)
}

val noActions = Actions({ null }, {}, { true }, {}, { _, _ -> }, {})
fun updates() = UpdateViewModel(Updater(RuntimeEnvironment.getApplication(), "https://127.0.0.1:1"), RuntimeEnvironment.getApplication().getSharedPreferences("u", Context.MODE_PRIVATE), "1.0")
val offline: () -> Nothing = { throw IOException("offline") }
