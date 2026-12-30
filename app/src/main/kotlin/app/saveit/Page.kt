package app.saveit

import org.json.JSONException
import org.json.JSONObject
import saveit.core.Failure
import saveit.core.Format
import saveit.core.Formats
import saveit.core.ListedVideo

/** What a link leads to. @property only filled in when there is one video and the engine already read it */
data class Found(val videos: List<ListedVideo>, val only: VideoDetails?, val more: Boolean)

/** Reads the engine's answer: one line of JSON for each video. */
internal object Page {
    const val SIZE = 50

    fun found(out: String, asked: String, from: Int): Found {
        val lines = out.lineSequence().filter { it.startsWith("{") }.map(::parse).toList()
        val videos = lines.mapIndexed { index, line ->
            val place = line.number("playlist_index")
            val title = line.text("title")
            if (line.text("_type").orEmpty().startsWith("url")) {
                // Has an address of its own. It comes from a web page, so only web addresses count.
                val own = line.text("url")?.takeIf { it.startsWith("https://") || it.startsWith("http://") } ?: return@mapIndexed null
                ListedVideo(own, title ?: own)
            } else ListedVideo(asked, title ?: "Video ${place ?: from + index}", place)
        }.filterNotNull().distinct()
        // Videos of one post often share its name.
        val twice = videos.groupingBy(ListedVideo::title).eachCount().filterValues { it > 1 }.keys
        val count = mutableMapOf<String, Int>()
        val named = videos.map { if (it.title in twice) it.copy(title = "${it.title} (${it.part ?: count.merge(it.title, 1, Int::plus)})") else it }
        return Found(
            named, lines.singleOrNull()?.takeIf { it.optJSONArray("formats") != null }?.let(::details),
            more = (lines.lastOrNull()?.number("playlist_index") ?: 0) >= from + SIZE - 1,
        )
    }

    fun details(video: JSONObject): VideoDetails {
        val formats = video.optJSONArray("formats")
        return VideoDetails(
            title = video.text("title") ?: video.text("webpage_url").orEmpty(),
            thumbnail = video.text("thumbnail"),
            seconds = video.optDouble("duration").takeIf { it > 0 }?.toInt(),
            qualities = Formats.qualities((0 until (formats?.length() ?: 0)).map { index ->
                val format = formats!!.getJSONObject(index)
                Format(format.number("width"), format.number("height"), format.text("vcodec") != "none")
            }),
        )
    }

    fun parse(text: String): JSONObject = try { JSONObject(text) } catch (e: JSONException) {
        throw EngineException(Failure.UNKNOWN, "Unreadable answer: ${e.message?.take(200)}")
    }

    private fun JSONObject.text(name: String) = if (isNull(name)) null else optString(name).ifEmpty { null }
    private fun JSONObject.number(name: String) = if (isNull(name)) null else optInt(name).takeIf { it > 0 }
}
