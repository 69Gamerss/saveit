package app.saveit

import android.content.SharedPreferences
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.edit
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import saveit.core.Choice
import saveit.core.Failure
import saveit.core.Instagram
import saveit.core.Links
import saveit.core.ListPage
import saveit.core.ListedVideo
import saveit.core.Pornhub
import saveit.core.PornhubLink

sealed interface Sheet {
    val url: String
    data class Reading(override val url: String) : Sheet
    data class Pick(override val url: String, val details: VideoDetails, val audio: Boolean = true, val part: Int? = null) : Sheet
    data class PickMany(override val url: String, val videos: List<ListedVideo>, val more: Boolean, val loading: Boolean = false, val failure: Failure? = null,
        /** keys of what is ticked from the start */ val picked: Set<String> = emptySet()) : Sheet
    /** @property item the download that failed, or null when the link could not even be read */
    data class Failed(override val url: String, val failure: Failure, val report: String, val item: Download? = null) : Sheet
}

sealed interface EngineState {
    data object Idle : EngineState
    data object Checking : EngineState
    data object Nothing : EngineState
    data object Failed : EngineState
    data class Updated(val version: String) : EngineState
}

/** What the screens need from the app. Tests bring their own. */
interface Backend {
    fun details(url: String): VideoDetails
    fun look(url: String, from: Int, whole: Boolean): Found
    fun list(link: PornhubLink): () -> ListPage?
    fun engineVersion(): String
    fun updateEngine(): String?
    fun signedIn(site: Site): Boolean
    fun forget(site: Site)
    fun delete(file: Uri)
}

class MainViewModel(
    val downloads: Downloads, private val backend: Backend, private val settings: SharedPreferences,
    private val io: CoroutineDispatcher = Dispatchers.IO, now: Long = System.currentTimeMillis(),
    /** Shows everything next to the story on screen, with that one ticked. */ private val browsing: Boolean = false,
) : ViewModel() {
    var sheet: Sheet? by mutableStateOf(null); private set
    var noLink by mutableStateOf(false); private set
    var hideNew by mutableStateOf(settings.getBoolean(HIDE, false)); private set
    var engine: EngineState by mutableStateOf(EngineState.Idle); private set
    var engineVersion: String? by mutableStateOf(null); private set
    val signedIn = mutableStateMapOf<Site, Boolean>()
    private var reading: Job? = null
    private var next: (() -> ListPage?)? = null

    init {
        refreshSignIns()
        viewModelScope.launch {
            engineVersion = attempt { backend.engineVersion() }
            if (!browsing && now - settings.getLong(ENGINE_CHECKED, 0) !in 0 until TimeUnit.DAYS.toMillis(1)) updateEngine(asked = false)
        }
    }

    fun open(text: String) {
        val url = Links.find(text)
        noLink = url == null
        if (url != null) read(url)
    }

    fun typed() { noLink = false }

    fun read(url: String) {
        reading?.cancel()
        next = null
        sheet = Sheet.Reading(url)
        reading = viewModelScope.launch {
            val result = withContext(io) {
                try {
                    when (val link = Pornhub.parse(url)) {
                        is PornhubLink.Gif -> Sheet.Pick(url, VideoDetails("GIF ${link.id}", null, null, emptyList()), audio = false)
                        is PornhubLink.Playlist, is PornhubLink.Profile -> {
                            val more = backend.list(link).also { next = it }
                            val page = more()
                            Sheet.PickMany(url, page?.videos.orEmpty(), page?.next != null)
                        }
                        is PornhubLink.Video -> Sheet.Pick(url, backend.details(link.url))
                        null -> look(url)
                    }
                } catch (e: Exception) { failed(url, e) }
            }
            sheet = result
        }
    }

    private fun look(url: String): Sheet {
        val found = backend.look(url, 1, browsing)
        found.videos.singleOrNull()?.takeIf { !found.more }?.let { return Sheet.Pick(it.url, found.only ?: backend.details(it.url), part = it.part) }
        var from = 1
        next = { from += Page.SIZE; backend.look(url, from, browsing).let { ListPage(it.videos, if (it.more) url else null) } }
        val here = if (browsing) Instagram.parse(url)?.let { link -> link.item?.let(link::only) } else null
        return Sheet.PickMany(url, found.videos, found.more, picked = found.videos.filter { it.url == here }.map(ListedVideo::key).toSet())
    }

    /** Lets the user choose from what a page already shows. */
    fun choose(url: String, videos: List<ListedVideo>) {
        reading?.cancel()
        next = null
        sheet = Sheet.PickMany(url, videos, more = false)
    }

    fun loadMore() {
        val current = sheet as? Sheet.PickMany ?: return
        val more = next ?: return
        if (current.loading) return
        sheet = current.copy(loading = true, failure = null)
        reading = viewModelScope.launch {
            sheet = withContext(io) {
                try {
                    val page = more()
                    current.copy(videos = (current.videos + page?.videos.orEmpty()).distinctBy(ListedVideo::key), more = page?.next != null, failure = null)
                } catch (e: Exception) { current.copy(failure = failed(current.url, e).failure) }
            }
        }
    }

    private fun failed(url: String, e: Exception): Sheet.Failed = when (e) {
        is EngineException -> Sheet.Failed(url, e.failure, e.report)
        is IOException -> Sheet.Failed(url, Failure.NO_INTERNET, e.toString())
        is kotlinx.coroutines.CancellationException -> throw e
        else -> Sheet.Failed(url, Failure.UNKNOWN, e.toString())
    }

    fun explain(item: Download) {
        reading?.cancel()
        sheet = Sheet.Failed(item.url, item.failure ?: Failure.UNKNOWN, item.report.orEmpty(), item)
    }

    fun again(failed: Sheet.Failed) {
        if (failed.item == null) read(failed.url) else { downloads.retry(failed.item.id); close() }
    }

    fun close() { reading?.cancel(); next = null; sheet = null }

    fun download(videos: List<ListedVideo>, choice: Choice, hidden: Boolean) {
        downloads.add(videos.map { Download(it.url, it.title, if (it.photo) Choice.Photo else choice, hidden, part = it.part) })
        close()
    }

    fun remove(item: Download) {
        downloads.remove(item.id)
        val file = item.file
        // A file in the gallery belongs to the user. A hidden one could never be reached again.
        if (item.hidden && file != null) viewModelScope.launch(io) { backend.delete(Uri.parse(file)) }
    }

    fun changeHideNew(on: Boolean) { hideNew = on; settings.edit { putBoolean(HIDE, on) } }
    fun refreshSignIns() = Site.entries.forEach { signedIn[it] = backend.signedIn(it) }
    fun signOut(site: Site) { backend.forget(site); refreshSignIns() }

    fun updateEngine(asked: Boolean = true) {
        if (engine == EngineState.Checking) return
        if (asked) engine = EngineState.Checking
        viewModelScope.launch {
            val result = withContext(io) {
                try { backend.updateEngine()?.let(EngineState::Updated) ?: EngineState.Nothing }
                catch (_: IOException) { EngineState.Failed } catch (_: EngineException) { EngineState.Failed }
            }
            if (result != EngineState.Failed) settings.edit { putLong(ENGINE_CHECKED, System.currentTimeMillis()) }
            if (result is EngineState.Updated) engineVersion = result.version
            engine = if (asked || result is EngineState.Updated) result else EngineState.Idle
        }
    }

    private suspend fun <T> attempt(block: () -> T): T? = withContext(io) { try { block() } catch (_: EngineException) { null } }

    companion object {
        private const val HIDE = "hide"
        private const val ENGINE_CHECKED = "engine checked"
        private val EXTRACTOR = Regex("""ERROR: \[([A-Za-z0-9]+(?::[A-Za-z0-9]+)*)] """)
        private val STATUS = Regex("""\b(?:HTTP Error|Answer) (\d{3})\b""")
        private val KNOWN = listOf(
            "Cannot parse data", "Unable to extract", "No video formats found", "Unsupported URL", "Unable to download webpage",
            "Unable to download JSON metadata", "Requested format is not available", "No video found", "empty media response",
            "Unreadable answer", "Finished without a file", "No GIF file in page", "timed out", "ffmpeg", "Postprocessing",
        )

        /**
         * For public problem reports. Built only from facts known to be harmless, never by masking the raw text:
         * that can hold video names, user names and links in any form.
         */
        fun publicReport(url: String, report: String, version: String?): String {
            // The front of a host can be a user name, as in name.example.com.
            val site = runCatching { java.net.URI(url).host }.getOrNull()?.split('.')?.takeLast(2)?.joinToString(".")
            return listOfNotNull(
                "Site: $site", "Engine: $version", "Problem: ${Failure.of(report)}",
                EXTRACTOR.find(report)?.let { "Reader: ${it.groupValues[1]}" },
                STATUS.find(report)?.let { "Answer: ${it.groupValues[1]}" },
                KNOWN.filter { it in report }.takeIf { it.isNotEmpty() }?.let { "Details: ${it.joinToString()}" },
            ).joinToString("\n")
        }
    }
}
