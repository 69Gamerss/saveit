package app.saveit

import java.io.File
import java.io.IOException
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import saveit.core.Failure
import saveit.core.Format
import saveit.core.Formats
import saveit.core.Instagram
import saveit.core.InstagramLink
import saveit.core.ListedVideo
import saveit.core.Manifest
import saveit.core.MediaFile

/** One photo or video. @property files what the site has of it: one picture, one whole video, or picture and sound apart in several qualities */
data class ReelItem(val id: String, val files: List<MediaFile>, val details: VideoDetails) {
    /** The way yt-dlp writes down what it knows about a video, so that it can choose, download and join. */
    fun forEngine(): String = JSONObject().put("id", id).put("title", details.title).put("extractor", "instagram").put("extractor_key", "Instagram")
        .put("duration", details.seconds).put("formats", JSONArray(files.mapIndexed { index, file ->
            JSONObject().put("format_id", "$index").put("url", file.url).put("ext", if (file.video == null) "m4a" else "mp4").put("protocol", "https")
                .put("width", file.width).put("height", file.height).put("vcodec", file.video ?: "none").put("acodec", file.audio ?: "none")
                .put("tbr", file.bitrate?.let { it / 1000.0 }).put("http_headers", JSONObject(InstagramReels.HEADERS))
        })).toString()
}

/** Reads stories, highlights and posts. yt-dlp fails on stories, does not know the shared form of highlights, and leaves out photos. */
class InstagramReels(
    private val signIn: () -> String?, private val now: () -> Long = System::currentTimeMillis, private val pause: (Long) -> Unit = { Thread.sleep(it) },
    private val visit: (String?) -> (String, Map<String, String>) -> Pair<String, String> = { cookies ->
        Visit(cookies, site = Site.INSTAGRAM).let { visit -> { address, headers -> visit.page(address, headers) to visit.arrived } }
    },
) {
    private class Read(val session: String?, val time: Long, val items: List<ReelItem>)
    private val reads = object : LinkedHashMap<String, Read>() {
        override fun removeEldestEntry(eldest: Map.Entry<String, Read>) = size > 60
    }
    private var visited: Long? = null

    /** @param whole also what stands next to the one item that the link names */
    fun found(link: InstagramLink, whole: Boolean = false): Found {
        val items = if (whole) read(link) else items(link)
        return Found(items.map { ListedVideo(link.only(it.id), it.details.title, null, it.details.photo, it.details.thumbnail, it.details.seconds) }, items.singleOrNull()?.details, more = false)
    }

    /** One photo or video, for its download. */
    fun item(link: InstagramLink): ReelItem = items(link).first()

    private fun items(link: InstagramLink): List<ReelItem> {
        val all = read(link)
        val item = link.item ?: return all
        return listOf(all.find { it.id == item } ?: throw EngineException(Failure.GONE, "Story is gone"))
    }

    /** Many downloads of one reel share one visit: addresses last for hours, and quick visits put the user's account at risk. */
    @Synchronized private fun read(link: InstagramLink): List<ReelItem> {
        val cookies = signIn()
        // The site renews its other cookies all the time.
        val session = cookies?.let { SESSION.find(it)?.groupValues?.get(1) ?: it }
        reads[link.whole]?.takeIf { it.session == session && now() - it.time in 0 until KEEP && (link.item == null || it.items.any { item -> item.id == link.item }) }
            ?.let { return it.items }
        return load(link, cookies).also { reads.remove(link.whole); reads[link.whole] = Read(session, now(), it) }
    }

    private fun load(link: InstagramLink, cookies: String?): List<ReelItem> {
        // Many posts can be chosen at once. Nobody opens them that fast by hand.
        visited?.let { it + GAP - now() }?.takeIf { it in 1..GAP }?.let(pause)
        visited = now()
        val ask = visit(cookies)
        val (html, arrived) = ask(link.page, PAGE)
        inPage(html, link)?.let { return items(it, link) }
        if (cookies == null || "/accounts/login" in arrived) throw EngineException(Failure.SIGN_IN, "Log in to see this")
        // Not in the page: ask the way the page's own script does.
        val answer = try {
            JSONObject(ask(API + when (link) {
                is InstagramLink.Post -> "/media/${link.number}/info/"
                is InstagramLink.Highlight -> "/feed/reels_media/?reel_ids=highlight:${link.id}"
                is InstagramLink.Story -> "/feed/reels_media/?reel_ids=" + (OWNER.find(html)?.groupValues?.get(1)
                    ?: JSONObject(ask("$API/users/web_profile_info/?username=${link.user}", SCRIPT).first).getJSONObject("data").getJSONObject("user").getString("id"))
            }, SCRIPT).first)
        } catch (e: JSONException) {
            throw EngineException(Failure.SITE_CHANGED, "Unable to extract: nothing in page, unreadable answer")
        } catch (e: IOException) {
            if (e.message == "Answer 401") throw EngineException(Failure.SIGN_IN, "Log in to see this")
            throw EngineException(Failure.SITE_CHANGED, "Unable to extract: nothing in page, ${e.message}")
        }
        find(answer, link)?.let { return items(it, link) }
        if (answer.optJSONObject("reels")?.length() == 0) throw EngineException(Failure.GONE, "Story is gone")
        throw EngineException(Failure.SITE_CHANGED, "Unable to extract: nothing in answer")
    }

    companion object {
        private const val KEEP = 10 * 60 * 1000L
        private const val GAP = 1500L
        private const val API = "https://www.instagram.com/api/v1"
        private val DATA = Regex("""<script type="application/json"[^>]*>(.*?)</script>""", RegexOption.DOT_MATCHES_ALL)
        private val OWNER = Regex(""""reel_ids_arr"\s*:\s*\["(\d+)"""")
        private val SESSION = Regex("""(?:^|;\s*)sessionid=([^;]+)""")
        // Without these the site sends an empty page that its scripts fill later.
        private val PAGE = mapOf(
            "Accept" to "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8", "Accept-Language" to "en-us,en;q=0.5", "Sec-Fetch-Mode" to "navigate",
        )
        private val SCRIPT = PAGE + mapOf(
            "Accept" to "*/*", "X-IG-App-ID" to "936619743392459", "X-ASBD-ID" to "359341", "X-IG-WWW-Claim" to "0", "Origin" to "https://www.instagram.com",
        )
        val HEADERS = mapOf("Referer" to "https://www.instagram.com/")

        fun photo(item: ReelItem, folder: File, cancelled: () -> Boolean, onProgress: (Float) -> Unit): File {
            val address = item.files.first().url
            val type = address.substringBefore('?').substringAfterLast('.').lowercase().takeIf { it in setOf("jpg", "webp", "heic", "png") } ?: "jpg"
            val file = File(folder.apply { mkdirs() }, "${Formats.fileName(item.details.title)}.$type")
            // Without the sign-in: the picture server needs none.
            Visit(null, site = Site.INSTAGRAM).save(address, HEADERS.getValue("Referer"), file, cancelled, onProgress)
            return file
        }

        private fun inPage(html: String, link: InstagramLink): JSONObject? = DATA.findAll(html).map { it.groupValues[1] }
            .filter { "\"image_versions2\"" in it || "\"video_versions\"" in it }
            .firstNotNullOfOrNull { try { find(JSONObject(it), link) } catch (_: JSONException) { null } }

        /** The page can hold things of other people too, so the owner, number or code has to match. */
        private fun find(value: Any?, link: InstagramLink): JSONObject? = when (value) {
            is JSONObject -> value.takeIf { matches(it, link) } ?: value.keys().asSequence().firstNotNullOfOrNull { find(value.opt(it), link) }
            is JSONArray -> (0 until value.length()).firstNotNullOfOrNull { find(value.opt(it), link) }
            else -> null
        }

        private fun matches(found: JSONObject, link: InstagramLink): Boolean {
            if (link is InstagramLink.Post) return found.optString("code") == link.code && found.has("pk") && entries(found, link).any { files(it).isNotEmpty() }
            if (found.optJSONArray("items")?.optJSONObject(0)?.has("pk") != true) return false
            val id = found.optString("id")
            return if (link is InstagramLink.Highlight) id.removePrefix("highlight:") == link.id
            else !id.startsWith("highlight:") && found.optJSONObject("user")?.optString("username").equals((link as InstagramLink.Story).user, ignoreCase = true)
        }

        private fun entries(found: JSONObject, link: InstagramLink): List<JSONObject> =
            if (link is InstagramLink.Post) found.optJSONArray("carousel_media").objects().ifEmpty { listOf(found) } else found.optJSONArray("items").objects()

        private fun moving(entry: JSONObject) = entry.optInt("media_type") == 2 || entry.optJSONArray("video_versions").objects().isNotEmpty()

        private fun silent(entry: JSONObject) = !entry.optBoolean("has_audio", true)

        private fun files(entry: JSONObject): List<MediaFile> {
            if (!moving(entry)) return listOfNotNull(pictures(entry).maxByOrNull { it.optInt("width") }?.let { MediaFile(it.optString("url"), null, null, null, null) })
            val apart = Manifest.files(entry.optString("video_dash_manifest")).filter { Instagram.isMediaServer(it.url) }
            // Sharper than the whole file, but only useful with all of its sound.
            if (apart.any { it.video != null } && (silent(entry) || apart.any { it.audio != null })) return apart
            val whole = entry.optJSONArray("video_versions").objects().filter { Instagram.isMediaServer(it.optString("url")) }.maxByOrNull { it.optInt("width") } ?: return emptyList()
            val (from, prefix) = if (whole.optInt("width") > 0) whole to "" else entry to "original_"
            return listOf(MediaFile(whole.optString("url"), from.optInt("${prefix}width").takeIf { it > 0 }, from.optInt("${prefix}height").takeIf { it > 0 }, "avc1", "mp4a.40.2".takeUnless { silent(entry) }))
        }

        private fun pictures(entry: JSONObject) = entry.optJSONObject("image_versions2")?.optJSONArray("candidates").objects().filter { Instagram.isMediaServer(it.optString("url")) }

        private fun items(found: JSONObject, link: InstagramLink): List<ReelItem> {
            val owner = found.optJSONObject("user")?.optString("username").orEmpty().ifEmpty { (link as? InstagramLink.Story)?.user ?: "Instagram" }
            fun text(value: String?, other: String) = value?.lineSequence()?.first()?.trim()?.take(50)?.ifEmpty { null } ?: other
            val name = when (link) {
                is InstagramLink.Story -> "story"
                is InstagramLink.Highlight -> text(found.optString("title").takeIf { !found.isNull("title") }, "highlight")
                is InstagramLink.Post -> text(found.optJSONObject("caption")?.optString("text"), "post")
            }
            val entries = entries(found, link)
            return entries.mapIndexedNotNull { index, entry ->
                // The still of a video that cannot be read is not what the user asked for.
                val files = files(entry).ifEmpty { return@mapIndexedNotNull null }
                val still = pictures(entry).sortedBy { it.optInt("width") }
                val number = if (link is InstagramLink.Post && entries.size == 1) "" else " ${index + 1}"
                ReelItem(entry.optString("pk"), files, VideoDetails(
                    "$owner $name$number", (still.find { it.optInt("width") >= 300 } ?: still.lastOrNull())?.optString("url"), entry.optDouble("video_duration").takeIf { it > 0 }?.toInt(),
                    Formats.qualities(files.map { Format(it.width, it.height, it.video != null) }), photo = !moving(entry), silent = moving(entry) && silent(entry),
                ))
            }.ifEmpty { throw EngineException(Failure.SITE_CHANGED, "Unable to extract: no files") }
        }

        private fun JSONArray?.objects() = (0 until (this?.length() ?: 0)).mapNotNull { this!!.optJSONObject(it) }
    }
}
