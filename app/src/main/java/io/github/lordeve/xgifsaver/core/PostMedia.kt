package io.github.lordeve.xgifsaver.core

import org.json.JSONArray
import org.json.JSONObject

/**
 * 帖子里的一段动图或视频；X 上的 GIF 实际也是 MP4。
 *
 * @property bestUrl 最高清的 MP4，用来保存原片
 * @property smallUrl 够做 GIF 用的较小一档，省流量
 * @property durationMs 时长；动图没有这项信息，为 0
 */
data class Clip(
    val id: String,
    val isGif: Boolean,
    val bestUrl: String,
    val smallUrl: String,
    val thumbUrl: String?,
    val durationMs: Long,
)

data class Post(val id: String, val author: String, val clips: List<Clip>)

/** 解析 FxTwitter / vxTwitter 两个公开接口的返回。 */
object PostMedia {
    private val SIZE_IN_URL = Regex("""/(\d+)x(\d+)/""")
    private const val WANTED_SHORT_SIDE = 480

    fun fromFx(id: String, json: String): Post {
        val tweet = JSONObject(json).getJSONObject("tweet")
        val clips = fxClips(tweet).ifEmpty { tweet.optJSONObject("quote")?.let(::fxClips).orEmpty() }
        return Post(id, tweet.optJSONObject("author")?.optString("screen_name").orEmpty(), clips)
    }

    fun fromVx(id: String, json: String): Post {
        val tweet = JSONObject(json)
        val clips = vxClips(tweet).ifEmpty { tweet.optJSONObject("qrt")?.let(::vxClips).orEmpty() }
        return Post(id, tweet.optString("user_screen_name"), clips)
    }

    private fun fxClips(tweet: JSONObject): List<Clip> =
        tweet.optJSONObject("media")?.optJSONArray("videos").objects().mapNotNull { video ->
            val mp4s = video.optJSONArray("formats").objects().filter { it.optString("container") == "mp4" }
            // 手机上兼容性最好的是 H.264，有就只在里面选。
            val urls = mp4s.filter { it.optString("codec") == "h264" }.ifEmpty { mp4s }
                .sortedBy { it.optLong("bitrate") }
                .map { it.optString("url") }
                .ifEmpty { listOf(video.optString("url")) }
            clip(video.optString("id"), video.optString("type"), urls, video.optString("thumbnail_url"),
                (video.optDouble("duration", 0.0) * 1000).toLong())
        }

    private fun vxClips(tweet: JSONObject): List<Clip> =
        tweet.optJSONArray("media_extended").objects().mapNotNull {
            clip(it.optString("id_str"), it.optString("type"), listOf(it.optString("url")),
                it.optString("thumbnail_url"), it.optLong("duration_millis"))
        }

    private fun clip(id: String, type: String, urls: List<String>, thumb: String, durationMs: Long): Clip? {
        val safe = urls.filter { it.startsWith("https://") }
        if (safe.isEmpty() || (type != "gif" && type != "video")) return null
        return Clip(id, type == "gif", best(safe), small(safe), thumb.takeIf { it.startsWith("https://") }, durationMs)
    }

    private fun shortSide(url: String): Int =
        SIZE_IN_URL.find(url)?.let { minOf(it.groupValues[1].toInt(), it.groupValues[2].toInt()) } ?: 0

    /** 传入的地址按码率从低到高排好，同一清晰度取码率高的。 */
    private fun best(urls: List<String>): String = urls.reversed().maxByOrNull(::shortSide)!!

    private fun small(urls: List<String>): String =
        urls.filter { shortSide(it) >= WANTED_SHORT_SIDE }.minByOrNull(::shortSide) ?: best(urls)

    private fun JSONArray?.objects(): List<JSONObject> =
        if (this == null) emptyList() else (0 until length()).mapNotNull { optJSONObject(it) }
}
