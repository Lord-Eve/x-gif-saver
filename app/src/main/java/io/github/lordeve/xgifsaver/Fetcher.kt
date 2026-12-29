package io.github.lordeve.xgifsaver

import io.github.lordeve.xgifsaver.core.Post
import io.github.lordeve.xgifsaver.core.PostLink
import io.github.lordeve.xgifsaver.core.PostMedia
import org.json.JSONException
import java.io.IOException
import java.io.OutputStream
import java.net.HttpURLConnection
import java.net.URL

/** 可以直接显示给用户的错误。 */
class UserError(message: String) : Exception(message)

/** 所有联网操作，都在后台线程调用。 */
object Fetcher {
    private class HttpError(val status: Int) : IOException("HTTP $status")

    fun post(text: String): Post {
        val id = PostLink.postId(text)
            ?: PostLink.shortLink(text)?.let { online { PostLink.postId(expand(it)) } }
            ?: throw UserError("没有找到帖子链接。请在 X 里对帖子点“分享”，再选本应用。")
        return online { lookUp(id) }
    }

    /** X 自己的免登录接口已经关闭，这里用两个公开的转发服务，一个不行换另一个。 */
    private fun lookUp(id: String): Post {
        val first = try {
            return PostMedia.fromFx(id, text("https://api.fxtwitter.com/status/$id"))
        } catch (e: IOException) {
            e
        } catch (e: JSONException) {
            IOException(e)
        }
        try {
            return PostMedia.fromVx(id, text("https://api.vxtwitter.com/i/status/$id"))
        } catch (e: IOException) {
            throw explain(first) ?: explain(e) ?: first
        } catch (e: JSONException) {
            throw explain(first) ?: UserError("暂时取不到这条帖子，过一会儿再试。")
        }
    }

    private fun explain(e: IOException): UserError? = when ((e as? HttpError)?.status) {
        null -> null
        401, 403 -> UserError("这条帖子来自私密账号，取不到。")
        404 -> UserError("帖子不存在，或者已经删除。")
        429 -> UserError("请求太频繁了，过一会儿再试。")
        else -> UserError("取帖子的服务暂时出错，过一会儿再试。")
    }

    fun download(url: String, out: OutputStream, progress: (Float) -> Unit) = online {
        open(url).use { conn ->
            val total = conn.contentLengthLong
            val buffer = ByteArray(1 shl 16)
            var done = 0L
            conn.inputStream.use { input ->
                while (true) {
                    val n = input.read(buffer)
                    if (n < 0) break
                    out.write(buffer, 0, n)
                    done += n
                    if (total > 0) progress(done.toFloat() / total)
                }
            }
            if (total in 0 until Long.MAX_VALUE && done != total) throw IOException("下载不完整")
        }
    }

    fun bytes(url: String): ByteArray = open(url).use { c -> c.inputStream.use { it.readBytes() } }

    private fun text(url: String) = bytes(url).toString(Charsets.UTF_8)

    private fun expand(short: String): String {
        val conn = URL(short).openConnection() as HttpURLConnection
        conn.connectTimeout = TIMEOUT
        conn.readTimeout = TIMEOUT
        conn.instanceFollowRedirects = false
        try {
            return conn.getHeaderField("Location").orEmpty()
        } finally {
            conn.disconnect()
        }
    }

    private fun open(url: String): Connection {
        val conn = URL(url).openConnection() as HttpURLConnection
        conn.connectTimeout = TIMEOUT
        conn.readTimeout = TIMEOUT
        conn.setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android)")
        val status = try {
            conn.responseCode
        } catch (e: IOException) {
            conn.disconnect()
            throw e
        }
        if (status != 200) {
            conn.disconnect()
            throw HttpError(status)
        }
        return Connection(conn)
    }

    private class Connection(private val conn: HttpURLConnection) : AutoCloseable {
        val inputStream get() = conn.inputStream
        val contentLengthLong get() = conn.contentLengthLong
        override fun close() = conn.disconnect()
    }

    private inline fun <T> online(block: () -> T): T = try {
        block()
    } catch (e: HttpError) {
        throw UserError("下载失败（${e.status}），过一会儿再试。")
    } catch (e: IOException) {
        throw UserError("连不上网络。看 X 要开的代理，也要对本应用生效。")
    }

    private const val TIMEOUT = 15_000
}
