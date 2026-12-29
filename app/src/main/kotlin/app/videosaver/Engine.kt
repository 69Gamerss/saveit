package app.videosaver

import android.content.Context
import com.yausername.ffmpeg.FFmpeg
import com.yausername.youtubedl_android.YoutubeDL
import com.yausername.youtubedl_android.YoutubeDLException
import com.yausername.youtubedl_android.YoutubeDLRequest
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.concurrent.locks.ReentrantReadWriteLock
import kotlin.concurrent.read
import org.json.JSONException
import org.json.JSONObject
import videosaver.core.Choice
import videosaver.core.Failure
import videosaver.core.Format
import videosaver.core.Formats

class EngineException(val failure: Failure, val report: String) : Exception(failure.name)
class CancelledException : Exception()

data class VideoDetails(val title: String, val thumbnail: String?, val seconds: Int?, val qualities: List<Int>)

/** The only place that knows yt-dlp. Every function blocks: call it off the main thread. */
class Engine(private val context: Context, private val vault: CookieVault) {
    // yt-dlp reads its own file while it runs, so it is replaced only when nothing runs.
    private val lock = ReentrantReadWriteLock()

    fun details(url: String): VideoDetails {
        val out = run(url, null, listOf("--dump-single-json", "--no-playlist", "--playlist-items", "1"), null)
        try {
            val root = JSONObject(out)
            val video = root.optJSONArray("entries")?.optJSONObject(0) ?: root
            val formats = video.optJSONArray("formats")
            return VideoDetails(
                title = video.text("title") ?: root.text("title") ?: url,
                thumbnail = video.text("thumbnail"),
                seconds = video.optDouble("duration").takeIf { it > 0 }?.toInt(),
                qualities = Formats.qualities((0 until (formats?.length() ?: 0)).map { index ->
                    val format = formats!!.getJSONObject(index)
                    Format(format.number("width"), format.number("height"), format.text("vcodec") != "none")
                }),
            )
        } catch (e: JSONException) {
            throw EngineException(Failure.UNKNOWN, "Unreadable answer: ${e.message?.take(200)}")
        }
    }

    /** Downloads into [folder], which has to be empty, and returns the finished file. */
    fun download(id: String, url: String, choice: Choice, folder: File, onProgress: (Float) -> Unit): File {
        folder.mkdirs()
        val options = Formats.options(choice) + listOf(
            "--no-playlist", "--playlist-items", "1", "--no-mtime", "--newline", "--retries", "5",
            "-o", "${folder.path}/%(title).80B [%(id).40B].%(ext)s",
        )
        run(url, id, options) { percent -> if (percent >= 0) onProgress(percent / 100) }
        return folder.listFiles().orEmpty().filter { it.extension !in UNFINISHED }.maxByOrNull(File::length)
            ?: throw EngineException(Failure.UNKNOWN, "Finished without a file")
    }

    fun cancel(id: String) { YoutubeDL.destroyProcessById(id) }

    fun version(): String = run(null, null, listOf("--version"), null).trim()

    private fun run(url: String?, id: String?, options: List<String>, onProgress: ((Float) -> Unit)?): String = lock.read {
        val cookies = url?.let(vault::export)
        try {
            YoutubeDL.init(context)
            FFmpeg.init(context)
            val request = YoutubeDLRequest(listOfNotNull(url))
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
            val sums = connect("$RELEASES/download/$latest/SHA2-256SUMS").inputStream.use { it.readBytes().decodeToString() }
            val expected = sums.lineSequence().map { it.trim().split(Regex("""\s+\*?""")) }.firstOrNull { it.getOrNull(1) == "yt-dlp" }?.first()
            val actual = MessageDigest.getInstance("SHA-256").digest(new.readBytes()).joinToString("") { "%02x".format(it) }
            if (actual != expected) throw IOException("Checksum does not match")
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
        setRequestProperty("User-Agent", "VideoSaver")
    }

    private fun JSONObject.text(name: String) = if (isNull(name)) null else optString(name).ifEmpty { null }
    private fun JSONObject.number(name: String) = if (isNull(name)) null else optInt(name).takeIf { it > 0 }

    private companion object {
        const val RELEASES = "https://github.com/yt-dlp/yt-dlp/releases"
        val VERSION = Regex("""\d{4}\.\d{2}\.\d{2}(\.\d+)?""")
        val UNFINISHED = setOf("part", "ytdl", "temp", "tmp")
    }
}
