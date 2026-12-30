package app.saveit

import java.io.IOException
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import org.json.JSONTokener
import saveit.core.Choice
import saveit.core.Failure
import saveit.core.Formats
import saveit.core.Pornhub
import saveit.core.PornhubLink

/** @property lines quality as the site names it, such as 720 */
data class PornhubMedia(val lines: Int, val address: String)

/**
 * Reads the page of one video. The site refuses the engine's own request for it on phones, but not the engine's request for the video.
 * Addresses expire, so they are looked up again for each download.
 */
class PornhubVideo private constructor(val details: VideoDetails, private val media: List<PornhubMedia>) {
    /** The best one that is not above the wish, or else the smallest. */
    fun media(choice: Choice): PornhubMedia {
        val wish = (choice as? Choice.Video)?.lines ?: return if (choice is Choice.Audio) media.last() else media.first()
        return media.firstOrNull { it.lines <= wish } ?: media.last()
    }

    companion object {
        private val VARIABLES = Regex("""var\s+flashvars_\d+\s*=\s*(?=\{)""")
        val HEADERS = mapOf("Origin" to "https://www.pornhub.com", "Referer" to "https://www.pornhub.com/")

        fun read(link: PornhubLink.Video, signIn: String?): PornhubVideo {
            val visit = Visit(signIn)
            val html = visit.page(link.url)
            if (Pornhub.parse(visit.arrived) != link) throw EngineException(Failure.GONE, "Sent to another page")
            return read(html) { address -> visit.page(address) }
        }

        /** @param load reads one more address of the same visit */
        fun read(html: String, load: (String) -> String): PornhubVideo {
            val start = VARIABLES.find(html)?.range?.last ?: throw EngineException(Pornhub.whyNoVideo(html), "No video in page")
            val page = try { JSONTokener(html.substring(start + 1)).nextValue() as? JSONObject } catch (_: JSONException) { null }
                ?: throw EngineException(Failure.SITE_CHANGED, "Unreadable video list")
            val listed = page.optJSONArray("mediaDefinitions").objects()
            val found = listed.mapNotNull(::media).toMutableList()
            // The page names streams up to 1080p. Higher ones are behind one more address. Without it the streams still work.
            listed.map { it.optString("videoUrl") }.firstOrNull { "/video/get_media" in it && Site.of(it) == Site.PORNHUB }?.let { address ->
                try { found += JSONArray(load(address)).objects().mapNotNull(::media) }
                catch (_: IOException) {} catch (_: EngineException) {} catch (_: JSONException) {}
            }
            val media = found.distinctBy(PornhubMedia::lines).sortedByDescending(PornhubMedia::lines)
            if (media.isEmpty()) throw EngineException(Pornhub.whyNoVideo(html), "No address for the video")
            return PornhubVideo(
                VideoDetails(
                    Pornhub.title(html) ?: page.optString("video_title").ifEmpty { "Pornhub video" },
                    page.optString("image_url").takeIf { it.startsWith("https://") },
                    page.optInt("video_duration").takeIf { it > 0 },
                    media.map(PornhubMedia::lines),
                ),
                media,
            )
        }

        private fun media(item: JSONObject): PornhubMedia? {
            val lines = item.optString("quality").toIntOrNull()?.takeIf { it > 0 } ?: return null
            // These addresses go to the engine, so only the site's own video servers count.
            return item.optString("videoUrl").takeIf(Pornhub::isVideoServer)?.let { PornhubMedia(lines, it) }
        }

        private fun JSONArray?.objects() = (0 until (this?.length() ?: 0)).mapNotNull { this!!.optJSONObject(it) }
    }
}
