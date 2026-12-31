package app.saveit

import android.content.Context
import com.yausername.ffmpeg.FFmpeg
import com.yausername.youtubedl_android.YoutubeDL
import com.yausername.youtubedl_android.YoutubeDLException
import com.yausername.youtubedl_android.YoutubeDLRequest
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.locks.ReentrantReadWriteLock
import kotlin.concurrent.read
import saveit.core.Choice
import saveit.core.Failure
import saveit.core.Formats
import saveit.core.ReleaseCheck

class EngineException(val failure: Failure, val report: String) : Exception(failure.name)
class CancelledException : Exception()

data class VideoDetails(val title: String, val thumbnail: String?, val seconds: Int?, val qualities: List<Int>, val photo: Boolean = false, val silent: Boolean = false)

/** The only place that knows yt-dlp. Every function blocks: call it off the main thread. */
class Engine(private val context: Context, private val vault: CookieVault) {
    // yt-dlp reads its own file while it runs, so it is replaced only when nothing runs.
    private val lock = ReentrantReadWriteLock()

    fun details(url: String): VideoDetails {
        val root = Page.parse(run(url, null, listOf("--dump-single-json", "--no-playlist", "--playlist-items", "1"), null))
        return Page.details(root.optJSONArray("entries")?.optJSONObject(0) ?: root)
    }

    /** Lists what a page holds, [Page.SIZE] videos at a time, without opening every one of them. A broken one does not hide the others. */
    fun look(url: String, from: Int): Found = Page.found(
        run(url, null, listOf("--flat-playlist", "--no-playlist", "--playlist-items", "$from:${from + Page.SIZE - 1}"), null, flags = listOf("--dump-json", "--ignore-errors")),
        url, from,
    )

    /** Downloads what the app itself found out about a video. @param info in the engine's own form */
    fun download(id: String, info: String, choice: Choice, folder: File, title: String, onProgress: (Float) -> Unit): File {
        val file = File.createTempFile("session", null, context.cacheDir)
        try {
            file.writeText(info)
            return download(id, null, null, choice, folder, title, onProgress = onProgress, more = listOf("--load-info-json", file.path))
        } finally { file.delete() }
    }

    /** Downloads into [folder], which has to be empty, and returns the finished file. */
    fun download(id: String, url: String?, part: Int?, choice: Choice, folder: File, title: String? = null, headers: Map<String, String> = emptyMap(), more: List<String> = emptyList(), onProgress: (Float) -> Unit): File {
        folder.mkdirs()
        // A direct address does not know the title, so it comes from the page.
        val name = title?.let { Formats.fileName(it).replace("%", "%%") } ?: "%(title).80B [%(id).40B]"
        val options = Formats.options(choice) + more + headers.flatMap { listOf("--add-headers", "${it.key}:${it.value}") } + listOf(
            "--no-playlist", "--playlist-items", "${part ?: 1}", "--no-mtime", "--newline", "--retries", "5",
            // Videos in many small pieces: one slow piece does not hold up the rest. More than four gained nothing.
            "--concurrent-fragments", "4",
            "-o", "${folder.path}/$name.%(ext)s",
        )
        run(url, id, options, { percent -> if (percent >= 0) onProgress(percent / 100) })
        return folder.listFiles().orEmpty().filter { it.extension !in UNFINISHED }.maxByOrNull(File::length)
            ?: throw EngineException(Failure.UNKNOWN, "Finished without a file")
    }

    fun cancel(id: String) { YoutubeDL.destroyProcessById(id) }

    fun version(): String = run(null, null, listOf("--version"), null).trim()

    private fun run(url: String?, id: String?, options: List<String>, onProgress: ((Float) -> Unit)?, flags: List<String> = emptyList()): String = lock.read {
        val cookies = url?.let(vault::export)
        try {
            YoutubeDL.init(context)
            FFmpeg.init(context)
            val request = YoutubeDLRequest(listOfNotNull(url))
            // The library itself looks for these two, and sees only options given this way.
            flags.forEach(request::addOption)
            request.addCommands(options)
            cookies?.let { request.addCommands(listOf("--cookies", it.path)) }
            YoutubeDL.execute(request, id, false) { percent, _, _ -> onProgress?.invoke(percent) }.out
        } catch (_: YoutubeDL.CanceledException) {
            throw CancelledException()
        } catch (e: YoutubeDLException) {
            val text = e.message.orEmpty()
            throw EngineException(Failure.of(text), text.takeLast(2000))
        } finally {
            cookies?.delete()
        }
    }

    /** @return the new version, or null when there is nothing newer or a download is running */
    fun update(): String? {
        val installed = version()
        val latest = connect("$RELEASES/latest").run {
            requestMethod = "HEAD"
            instanceFollowRedirects = false
            getHeaderField("Location")?.substringAfterLast("/tag/", "")?.takeIf(VERSION::matches)
        } ?: throw IOException("No version")
        if (latest <= installed) return null
        val new = File(context.cacheDir, "yt-dlp.new")
        try {
            connect("$RELEASES/download/$latest/yt-dlp").inputStream.use { input -> new.outputStream().use(input::copyTo) }
            fun asset(name: String) = connect("$RELEASES/download/$latest/$name").inputStream.use { it.readBytes() }
            val key = context.resources.openRawResource(R.raw.ytdlp_key).use { it.readBytes() }
            ReleaseCheck.verify(new.readBytes(), "yt-dlp", asset("SHA2-256SUMS"), asset("SHA2-256SUMS.sig"), key)
            return if (replace(new, latest)) latest else null
        } finally {
            new.delete()
        }
    }

    private fun replace(new: File, version: String): Boolean {
        val write = lock.writeLock()
        if (!write.tryLock()) return false
        try {
            val current = File(context.noBackupFilesDir, "${YoutubeDL.baseName}/${YoutubeDL.ytdlpDirName}/${YoutubeDL.ytdlpBin}")
            val old = File(current.parentFile, "previous")
            current.copyTo(old, overwrite = true)
            try {
                new.copyTo(current, overwrite = true)
                if (version() != version) throw IOException("New engine does not start")
            } catch (e: Exception) {
                old.copyTo(current, overwrite = true)
                throw if (e is IOException) e else IOException("New engine does not start", e)
            } finally {
                old.delete()
            }
            return true
        } finally {
            write.unlock()
        }
    }

    private fun connect(address: String) = (URL(address).openConnection() as HttpURLConnection).apply {
        connectTimeout = 10_000
        readTimeout = 30_000
        setRequestProperty("User-Agent", "SaveIt")
    }

    private companion object {
        const val RELEASES = "https://github.com/yt-dlp/yt-dlp/releases"
        val VERSION = Regex("""\d{4}\.\d{2}\.\d{2}(\.\d+)?""")
        val UNFINISHED = setOf("part", "ytdl", "temp", "tmp")
    }
}
