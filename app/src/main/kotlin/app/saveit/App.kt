package app.saveit

import android.app.Application
import android.content.Intent
import androidx.core.content.ContextCompat
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import saveit.core.Choice
import saveit.core.Failure
import saveit.core.Instagram
import saveit.core.InstagramLink
import saveit.core.Pornhub
import saveit.core.PornhubLink

open class App : Application() {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    open val vault by lazy { CookieVault(this) }
    val engine by lazy { Engine(this, vault) }
    val reels by lazy { InstagramReels({ vault.header(Site.INSTAGRAM) }) }
    val saver by lazy { MediaSaver(this) }
    val downloads by lazy {
        Downloads(
            history = File(noBackupFilesDir, "downloads.json"), work = File(noBackupFilesDir, "work"), scope = scope,
            fetcher = { item, folder, cancelled, onProgress ->
                // Without an item only the engine can read the post.
                val reel = Instagram.parse(item.url)?.takeIf { it.item != null }
                if (reel != null) {
                    val found = reels.item(reel)
                    if (cancelled()) throw CancelledException()
                    if (found.details.photo) InstagramReels.photo(found, folder, cancelled, onProgress)
                    else engine.download(item.id, found.forEngine(), item.choice, folder, found.details.title, onProgress)
                } else when (val link = Pornhub.parse(item.url)) {
                    is PornhubLink.Gif -> PornhubGif.download(link, folder, cancelled, onProgress)
                    is PornhubLink.Video -> {
                        val video = PornhubVideo.read(link, vault.header(Site.PORNHUB))
                        if (cancelled()) throw CancelledException()
                        engine.download(item.id, video.media(item.choice).address, null, item.choice, folder, video.details.title, PornhubVideo.HEADERS, onProgress = onProgress)
                    }
                    else -> engine.download(item.id, item.url, item.part, item.choice, folder, onProgress = onProgress)
                }
            },
            keeper = { file, choice, hide -> saver.save(file, choice, hide).toString() },
            stop = { engine.cancel(it) },
            onStart = { ContextCompat.startForegroundService(this, Intent(this, DownloadService::class.java)) },
            opener = { item -> (Instagram.parse(item.url) as? InstagramLink.Post)?.takeIf { it.item == null && item.part == null }?.let { post -> { inside(post, item) } } },
        )
    }

    private fun inside(post: InstagramLink.Post, item: Download): List<Download> = try {
        reels.found(post).videos.map { Download(it.url, it.title, if (it.photo) Choice.Photo else item.choice, item.hidden) }
    } catch (e: EngineException) {
        // The engine knows other ways to a post, though not to its photos.
        if (e.failure == Failure.GONE) throw e
        emptyList()
    }

    override fun onCreate() {
        super.onCreate()
        vault.deleteLeftovers()
        WebSession.cleanUp(this)
    }
}
