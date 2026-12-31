package app.saveit

import android.app.Application
import android.content.Intent
import androidx.core.content.ContextCompat
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import saveit.core.Instagram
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
                // Without an item it was the engine that read the post.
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
        )
    }

    override fun onCreate() {
        super.onCreate()
        vault.deleteLeftovers()
        WebSession.cleanUp(this)
    }
}
