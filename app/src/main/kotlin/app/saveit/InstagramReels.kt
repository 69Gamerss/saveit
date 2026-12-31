package app.saveit

import java.io.File
import java.io.IOException
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import saveit.core.Failure
import saveit.core.Format
import saveit.core.Formats
import saveit.core.InstagramLink
import saveit.core.Instagram
import saveit.core.ListedVideo

/** @property address of the file */
data class ReelItem(val id: String, val address: String, val details: VideoDetails)

/** Reads stories and highlights. The site calls both a reel. */
class InstagramReels(
    private val signIn: () -> String?, private val now: () -> Long = System::currentTimeMillis,
    private val visit: (String?) -> (String, Map<String, String>) -> Pair<String, String> = { cookies ->
        Visit(cookies, site = Site.INSTAGRAM).let { visit -> { address, headers -> visit.page(address, headers) to visit.arrived } }
    },
) {
    private data class Read(val page: String, val cookies: String?, val time: Long, val items: List<ReelItem>)
    private var last: Read? = null

    fun found(link: InstagramLink): Found {
        val items = items(link)
        return Found(items.map { ListedVideo(link.only(it.id), it.details.title, photo = it.details.photo) }, items.singleOrNull()?.details, more = false)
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
        val whole = if (link is InstagramLink.Story) link.copy(item = null).page else link.page
        last?.takeIf { it.page == whole && it.cookies == cookies && now() - it.time in 0 until KEEP && (link.item == null || it.items.any { item -> item.id == link.item }) }
            ?.let { return it.items }
        return load(link, cookies).also { last = Read(whole, cookies, now(), it) }
    }

    private fun load(link: InstagramLink, cookies: String?): List<ReelItem> {
        val ask = visit(cookies)
        val (html, arrived) = ask(link.page, PAGE)
        inPage(html, link)?.let { return items(it, link) }
        if (cookies == null || "/accounts/login" in arrived) throw EngineException(Failure.SIGN_IN, "Log in to see this story")
        // Not in the page: ask the way the page's own script does.
        val answer = try {
            val id = when (link) {
                is InstagramLink.Highlight -> "highlight:${link.id}"
                is InstagramLink.Story -> OWNER.find(html)?.groupValues?.get(1)
                    ?: JSONObject(ask("$API/users/web_profile_info/?username=${link.user}", SCRIPT).first).getJSONObject("data").getJSONObject("user").getString("id")
            }
            JSONObject(ask("$API/feed/reels_media/?reel_ids=$id", SCRIPT).first)
        } catch (e: JSONException) {
            throw EngineException(Failure.SITE_CHANGED, "Unable to extract: no story in page, unreadable answer")
        } catch (e: IOException) {
            throw EngineException(Failure.SITE_CHANGED, "Unable to extract: no story in page, ${e.message}")
        }
        find(answer, link)?.let { return items(it, link) }
        if (answer.optJSONObject("reels")?.length() == 0) throw EngineException(Failure.GONE, "Story is gone")
        throw EngineException(Failure.SITE_CHANGED, "Unable to extract: no story in answer")
    }

    companion object {
        private const val KEEP = 10 * 60 * 1000L
        private const val API = "https://www.instagram.com/api/v1"
        private val DATA = Regex("""<script type="application/json"[^>]*>(.*?)</script>""", RegexOption.DOT_MATCHES_ALL)
        private val OWNER = Regex(""""reel_ids_arr"\s*:\s*\["(\d+)"""")
        // Without these the site sends an empty page that its scripts fill later.
        private val PAGE = mapOf(
            "Accept" to "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8", "Accept-Language" to "en-us,en;q=0.5", "Sec-Fetch-Mode" to "navigate",
        )
        private val SCRIPT = PAGE + mapOf(
            "Accept" to "*/*", "X-IG-App-ID" to "936619743392459", "X-ASBD-ID" to "359341", "X-IG-WWW-Claim" to "0", "Origin" to "https://www.instagram.com",
        )
        val HEADERS = mapOf("Referer" to "https://www.instagram.com/")

        fun photo(item: ReelItem, folder: File, cancelled: () -> Boolean, onProgress: (Float) -> Unit): File {
            val type = item.address.substringBefore('?').substringAfterLast('.').lowercase().takeIf { it in setOf("jpg", "webp", "heic", "png") } ?: "jpg"
            val file = File(folder.apply { mkdirs() }, "${Formats.fileName(item.details.title)}.$type")
            // Without the sign-in: the picture server needs none.
            Visit(null, site = Site.INSTAGRAM).save(item.address, HEADERS.getValue("Referer"), file, cancelled, onProgress)
            return file
        }

        private fun inPage(html: String, link: InstagramLink): JSONObject? = DATA.findAll(html).map { it.groupValues[1] }
            .filter { "\"items\"" in it && "\"pk\"" in it }
            .firstNotNullOfOrNull { try { find(JSONObject(it), link) } catch (_: JSONException) { null } }

        /** The page can hold reels of other people too, so the owner or number has to match. */
        private fun find(value: Any?, link: InstagramLink): JSONObject? = when (value) {
            is JSONObject -> value.takeIf { matches(it, link) } ?: value.keys().asSequence().firstNotNullOfOrNull { find(value.opt(it), link) }
            is JSONArray -> (0 until value.length()).firstNotNullOfOrNull { find(value.opt(it), link) }
            else -> null
        }

        private fun matches(reel: JSONObject, link: InstagramLink): Boolean {
            if (reel.optJSONArray("items")?.optJSONObject(0)?.has("pk") != true) return false
            val id = reel.optString("id")
            return when (link) {
                is InstagramLink.Highlight -> id.removePrefix("highlight:") == link.id
                is InstagramLink.Story -> !id.startsWith("highlight:") && reel.optJSONObject("user")?.optString("username").equals(link.user, ignoreCase = true)
            }
        }

        private fun items(reel: JSONObject, link: InstagramLink): List<ReelItem> {
            val owner = reel.optJSONObject("user")?.optString("username").orEmpty().ifEmpty { (link as? InstagramLink.Story)?.user ?: "Instagram" }
            val name = if (link is InstagramLink.Story || reel.isNull("title")) "story" else reel.optString("title").ifEmpty { "highlight" }
            fun best(files: JSONArray?) = files.objects().filter { Instagram.isVideoServer(it.optString("url")) }.maxByOrNull { it.optInt("width") }
            return reel.getJSONArray("items").objects().mapIndexedNotNull { index, item ->
                val moving = item.optJSONArray("video_versions").objects().isNotEmpty()
                val video = best(item.optJSONArray("video_versions"))
                val picture = best(item.optJSONObject("image_versions2")?.optJSONArray("candidates"))
                // The still of a video that cannot be read is not what the user asked for.
                val file = (if (moving) video else picture) ?: return@mapIndexedNotNull null
                val size = file.takeIf { it.optInt("width") > 0 } ?: item
                val prefix = if (size === item) "original_" else ""
                ReelItem(item.optString("pk"), file.optString("url"), VideoDetails(
                    "$owner $name ${index + 1}", picture?.optString("url"), item.optDouble("video_duration").takeIf { it > 0 }?.toInt(),
                    if (moving) Formats.qualities(listOf(Format(size.optInt("${prefix}width"), size.optInt("${prefix}height")))) else emptyList(), photo = !moving,
                ))
            }.ifEmpty { throw EngineException(Failure.SITE_CHANGED, "Unable to extract: story without files") }
        }

        private fun JSONArray?.objects() = (0 until (this?.length() ?: 0)).mapNotNull { this!!.optJSONObject(it) }
    }
}
