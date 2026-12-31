package app.saveit

import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import saveit.core.Choice
import saveit.core.Failure

enum class Status { WAITING, RUNNING, DONE, FAILED, CANCELLED }

data class Download(
    val url: String, val title: String, val choice: Choice, val hidden: Boolean,
    val id: String = UUID.randomUUID().toString(), val status: Status = Status.WAITING, val progress: Float = 0f,
    val failure: Failure? = null, val report: String? = null, val file: String? = null,
    /** which video of the page at [url] */
    val part: Int? = null,
) {
    val active get() = status == Status.WAITING || status == Status.RUNNING
}

/** Fetches one download into the folder and returns the file. */
fun interface Fetcher { fun fetch(download: Download, folder: File, cancelled: () -> Boolean, onProgress: (Float) -> Unit): File }
fun interface Keeper { fun keep(file: File, choice: Choice, hide: Boolean): String }

/** Queue and history. Lives as long as the process; DownloadService keeps the process alive. */
class Downloads(
    private val history: File, private val work: File, private val fetcher: Fetcher, private val keeper: Keeper,
    private val scope: CoroutineScope, private val io: CoroutineDispatcher = Dispatchers.IO,
    private val stop: (String) -> Unit = {}, private val onStart: () -> Unit = {},
) {
    private val items = MutableStateFlow(load())
    val all: StateFlow<List<Download>> = items
    private val slots = Semaphore(2)
    private val cancelled: MutableSet<String> = ConcurrentHashMap.newKeySet()

    init { work.deleteRecursively() }

    fun add(new: List<Download>) {
        items.update { new + it }
        persist()
        onStart()
        new.forEach(::launch)
    }

    fun retry(id: String) {
        val old = items.value.find { it.id == id && !it.active } ?: return
        val fresh = old.copy(id = UUID.randomUUID().toString(), status = Status.WAITING, progress = 0f, failure = null, report = null, file = null)
        items.update { list -> list.map { if (it.id == id) fresh else it } }
        persist()
        onStart()
        launch(fresh)
    }

    fun cancel(id: String) {
        cancelled += id
        change(id) { if (it.active) it.copy(status = Status.CANCELLED) else it }
        persist()
        scope.launch(io) { stop(id) }
    }

    fun remove(id: String) {
        items.update { list -> list.filterNot { it.id == id && !it.active } }
        persist()
    }

    private fun launch(item: Download) = scope.launch(io) {
        slots.withPermit {
            if (item.id in cancelled) return@withPermit
            change(item.id) { it.copy(status = Status.RUNNING) }
            val folder = File(work, item.id)
            val result: (Download) -> Download = try {
                val file = fetcher.fetch(item, folder, { item.id in cancelled }) { part ->
                    change(item.id) { if (it.status == Status.RUNNING) it.copy(progress = part.coerceIn(it.progress, 1f)) else it }
                }
                if (item.id in cancelled) throw CancelledException()
                val kept = keeper.keep(file, item.choice, item.hidden);
                { it.copy(status = Status.DONE, progress = 1f, file = kept) }
            } catch (_: CancelledException) {
                { it.copy(status = Status.CANCELLED) }
            } catch (e: EngineException) {
                { it.copy(status = Status.FAILED, failure = e.failure, report = e.report) }
            } catch (e: IOException) {
                val failure = Failure.of(e.toString()).takeIf { it != Failure.UNKNOWN } ?: Failure.NO_INTERNET;
                { it.copy(status = Status.FAILED, failure = failure, report = e.toString()) }
            } catch (e: RuntimeException) {
                { it.copy(status = Status.FAILED, failure = Failure.UNKNOWN, report = e.toString()) }
            }
            folder.deleteRecursively()
            change(item.id) { if (item.id in cancelled) it.copy(status = Status.CANCELLED) else result(it) }
            persist()
        }
    }

    private fun change(id: String, how: (Download) -> Download) = items.update { list -> list.map { if (it.id == id) how(it) else it } }

    @Synchronized private fun persist() {
        val json = JSONArray(items.value.map {
            JSONObject().put("id", it.id).put("url", it.url).put("title", it.title).put("hidden", it.hidden).put("status", it.status.name)
                .put("audio", it.choice is Choice.Audio).put("photo", it.choice is Choice.Photo).put("lines", (it.choice as? Choice.Video)?.lines)
                .put("failure", it.failure?.name).put("report", it.report).put("file", it.file).put("part", it.part)
        })
        val new = File(history.path + ".new")
        new.writeText(json.toString())
        Files.move(new.toPath(), history.toPath(), StandardCopyOption.REPLACE_EXISTING)
    }

    private fun load(): List<Download> = try {
        val json = JSONArray(history.takeIf(File::exists)?.readText() ?: "[]")
        (0 until json.length()).map { index ->
            val item = json.getJSONObject(index)
            fun text(name: String) = if (item.isNull(name)) null else item.getString(name)
            // Whatever ran when the app was closed has to be started again.
            val status = Status.valueOf(item.getString("status")).let { if (it == Status.WAITING || it == Status.RUNNING) Status.CANCELLED else it }
            Download(
                item.getString("url"), item.getString("title"),
                if (item.getBoolean("audio")) Choice.Audio else if (item.optBoolean("photo")) Choice.Photo else Choice.Video(if (item.isNull("lines")) null else item.getInt("lines")),
                item.getBoolean("hidden"), item.getString("id"), status, if (status == Status.DONE) 1f else 0f,
                text("failure")?.let { name -> Failure.entries.find { it.name == name } }, text("report"), text("file"),
                if (item.isNull("part")) null else item.getInt("part"),
            )
        }
    } catch (_: JSONException) { emptyList() }
}
