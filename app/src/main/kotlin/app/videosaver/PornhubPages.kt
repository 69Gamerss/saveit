package app.videosaver

import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import videosaver.core.Failure
import videosaver.core.ListPage
import videosaver.core.Pornhub
import videosaver.core.PornhubLink

/** Reads one playlist or profile, part by part. The site hands out later parts only to the same visit. */
class PornhubList(link: PornhubLink, signIn: String?) {
    private val visit = Visit(signIn)
    private var link = link
    private var first = ""
    private var number = 0
    private var next: String? = when (link) {
        is PornhubLink.Playlist -> link.url
        is PornhubLink.Profile -> link.url
        else -> throw IllegalArgumentException("Not a list")
    }

    /** @return null after the last part */
    fun more(): ListPage? {
        val address = next ?: return null
        var html = visit.page(address)
        if (number++ == 0) {
            // Users who became models are sent to another page.
            val arrived = Pornhub.parse(visit.arrived)
            if (link is PornhubLink.Profile && arrived is PornhubLink.Profile && arrived != link) {
                link = arrived
                html = visit.page(arrived.url)
            }
            first = html
        }
        val page = when (val list = link) {
            is PornhubLink.Playlist -> Pornhub.playlistPage(list, html, number, first)
            is PornhubLink.Profile -> Pornhub.profilePage(list, html, number)
            else -> error("Not a list")
        }
        next = page.next
        return page
    }
}

object PornhubGif {
    fun download(link: PornhubLink.Gif, folder: File, cancelled: () -> Boolean, onProgress: (Float) -> Unit): File {
        val visit = Visit(null)
        val address = Pornhub.gifFile(link, visit.page(link.url)) ?: throw EngineException(Failure.SITE_CHANGED, "No GIF file in page")
        val file = File(folder.apply { mkdirs() }, "Pornhub GIF ${link.id}.mp4")
        val answer = visit.open(address, referrer = link.url)
        val size = answer.contentLengthLong
        answer.inputStream.use { input -> file.outputStream().use { output ->
            val buffer = ByteArray(64 * 1024)
            var done = 0L
            while (true) {
                if (cancelled()) throw CancelledException()
                val read = input.read(buffer)
                if (read < 0) break
                output.write(buffer, 0, read)
                done += read
                if (size > 0) onProgress(done.toFloat() / size)
            }
            if (size > 0 && done != size) throw IOException("Got $done of $size bytes")
        } }
        return file
    }
}

private class Visit(signIn: String?) {
    private val cookies = linkedMapOf<String, String>().apply {
        signIn?.split(';')?.map(String::trim)?.filter { '=' in it }?.forEach { put(it.substringBefore('='), it.substringAfter('=')) }
    }
    var arrived = ""; private set

    fun page(address: String): String {
        val answer = open(address)
        val html = answer.inputStream.use { it.readBytes().decodeToString() }
        arrived = answer.url.toString()
        answer.headerFields.filterKeys { it.equals("Set-Cookie", ignoreCase = true) }.values.flatten().forEach {
            val pair = it.substringBefore(';')
            cookies[pair.substringBefore('=')] = pair.substringAfter('=')
        }
        return html
    }

    fun open(address: String, referrer: String? = null): HttpURLConnection {
        val connection = URL(address).openConnection() as HttpURLConnection
        connection.connectTimeout = 15_000
        connection.readTimeout = 30_000
        // The phone version of these pages leaves out the list.
        connection.setRequestProperty("User-Agent", COMPUTER)
        referrer?.let { connection.setRequestProperty("Referer", it) }
        if (cookies.isNotEmpty() && Site.of(address) == Site.PORNHUB) {
            connection.setRequestProperty("Cookie", cookies.entries.joinToString("; ") { "${it.key}=${it.value}" })
        }
        when (val code = connection.responseCode) {
            200 -> return connection
            404, 410 -> throw EngineException(Failure.GONE, "Answer $code")
            403, 429, 451 -> throw EngineException(Failure.BLOCKED, "Answer $code")
            else -> throw IOException("Answer $code")
        }
    }

    private companion object {
        const val COMPUTER = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/143.0.0.0 Safari/537.36"
    }
}
