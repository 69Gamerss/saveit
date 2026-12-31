package app.saveit

import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import saveit.core.Failure
import saveit.core.ListPage
import saveit.core.Pornhub
import saveit.core.PornhubLink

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
        visit.save(address, link.url, file, cancelled, onProgress)
        return file
    }
}

/** One visit to the site. Follows redirects itself, so that cookies are checked against every host on the way. */
internal class Visit(signIn: String?, private val pause: Long = 3000, private val site: Site = Site.PORNHUB, private val connect: (String) -> HttpURLConnection = { URL(it).openConnection() as HttpURLConnection }) {
    private val cookies = linkedMapOf<String, String>()
    var arrived = ""; private set

    init { signIn?.split(';')?.forEach(::remember) }

    private fun remember(cookie: String) {
        val pair = cookie.trim()
        if ('=' in pair) cookies[pair.substringBefore('=')] = pair.substringAfter('=')
    }

    fun page(address: String, headers: Map<String, String> = emptyMap()): String = open(address, headers = headers).inputStream.use { it.readBytes().decodeToString() }

    fun save(address: String, referrer: String, file: File, cancelled: () -> Boolean, onProgress: (Float) -> Unit) {
        val answer = open(address, referrer)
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
    }

    fun open(address: String, referrer: String? = null, headers: Map<String, String> = emptyMap()): HttpURLConnection {
        var current = address
        var patient = true
        repeat(MOST_REDIRECTS) {
            if (!current.startsWith("https://")) throw IOException("Not a secure address")
            val own = Site.of(current) == site
            val connection = connect(current)
            connection.instanceFollowRedirects = false
            connection.connectTimeout = 15_000
            connection.readTimeout = 30_000
            // The phone version of these pages leaves out the list.
            connection.setRequestProperty("User-Agent", COMPUTER)
            headers.forEach(connection::setRequestProperty)
            referrer?.let { connection.setRequestProperty("Referer", it) }
            if (own && cookies.isNotEmpty()) {
                connection.setRequestProperty("Cookie", cookies.entries.joinToString("; ") { "${it.key}=${it.value}" })
            }
            val code = connection.responseCode
            if (own) {
                connection.headerFields.filterKeys { it.equals("Set-Cookie", ignoreCase = true) }.values.flatten()
                    .forEach { remember(it.substringBefore(';')) }
            }
            when (code) {
                200 -> { arrived = current; return connection }
                301, 302, 303, 307, 308 -> {
                    current = URL(URL(current), connection.getHeaderField("Location") ?: throw IOException("Redirect to nowhere")).toString()
                    connection.disconnect()
                }
                404, 410 -> throw EngineException(Failure.GONE, "Answer $code")
                // The site turns away quick visits for a moment. Waiting once is enough to tell that from a real block.
                403, 429 -> {
                    connection.disconnect()
                    if (!patient) throw EngineException(Failure.BLOCKED, "Answer $code")
                    patient = false
                    Thread.sleep(pause)
                }
                451 -> throw EngineException(Failure.BLOCKED, "Answer $code")
                else -> throw IOException("Answer $code")
            }
        }
        throw IOException("Too many redirects")
    }

    private companion object {
        const val MOST_REDIRECTS = 6
        const val COMPUTER = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/143.0.0.0 Safari/537.36"
    }
}
