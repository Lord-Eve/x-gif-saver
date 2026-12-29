package io.github.lordeve.xgifsaver

import android.content.Context
import android.graphics.ImageDecoder
import android.graphics.drawable.AnimatedImageDrawable
import android.graphics.drawable.Drawable
import android.net.Uri
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.ImageView
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import io.github.lordeve.xgifsaver.core.Cancelled
import io.github.lordeve.xgifsaver.core.Clip
import io.github.lordeve.xgifsaver.core.Gif
import io.github.lordeve.xgifsaver.core.GifMaker
import io.github.lordeve.xgifsaver.core.Mp4Repair
import io.github.lordeve.xgifsaver.core.SizePreset
import java.io.File
import java.io.IOException
import java.nio.ByteBuffer

/**
 * 帖子里一段动图或视频对应的卡片。
 * 动图自动转 GIF 并存进相册；普通视频等用户选存 MP4 还是转 GIF。
 */
class ClipCard(private val activity: MainActivity, view: ViewGroup, private val clip: Clip, private val name: String) {
    private val app: Context = activity.applicationContext
    private val preview: ImageView = view.findViewById(R.id.preview)
    private val info: TextView = view.findViewById(R.id.info)
    private val bar: ProgressBar = view.findViewById(R.id.bar)
    private val sendRow: View = view.findViewById(R.id.send_row)
    private val makeGif: Button = view.findViewById(R.id.make_gif)
    private val saveMp4: Button = view.findViewById(R.id.save_mp4)

    private var gifUri: Uri? = null
    private var mp4Uri: Uri? = null
    private var gifWanted = clip.isGif

    @Volatile private var job = 0
    @Volatile private var detached = false

    init {
        view.findViewById<View>(R.id.send_qq).setOnClickListener { gifUri?.let { sendToQq(it, Gallery.GIF) } }
        view.findViewById<View>(R.id.send_other).setOnClickListener {
            gifUri?.let { uri -> Sharing.toOthers(activity, uri, Gallery.GIF) }
        }
        makeGif.setOnClickListener {
            gifWanted = true
            convert()
        }
        saveMp4.setOnClickListener { mp4Uri?.let { Sharing.toOthers(activity, it, Gallery.MP4) } ?: saveOriginal() }
    }

    fun start() {
        loadThumbnail()
        if (gifWanted) {
            convert()
        } else {
            makeGif.visibility = View.VISIBLE
            val seconds = (clip.durationMs + 500) / 1000
            info.text = if (clip.durationMs > VIDEO_LIMIT_MS) {
                app.getString(R.string.long_video, seconds, VIDEO_LIMIT_MS / 1000)
            } else {
                app.getString(R.string.short_video, seconds)
            }
        }
    }

    fun onSizeChanged() {
        if (gifWanted) convert()
    }

    /** 界面关掉后不再更新画面，但正在做的 GIF 会做完并存好。 */
    fun detach() {
        detached = true
    }

    private fun convert() {
        val mine = ++job
        val preset = activity.preset
        makeGif.visibility = View.GONE
        sendRow.visibility = View.GONE
        bar.visibility = View.VISIBLE
        info.setText(R.string.downloading)
        report(mine, 0f)
        Work.convert.execute {
            if (mine != job) return@execute
            val result = runCatching {
                val mp4 = file(clip.smallUrl) { report(mine, it * 0.2f) }
                onUi(mine) { info.setText(R.string.converting) }
                val gif = toGif(mp4, preset, mine)
                gif to Gallery.save(app, "$name.gif", Gallery.GIF) { it.write(gif.bytes) }
            }
            val drawable = result.getOrNull()?.let { (gif, _) -> runCatching { decode(gif.bytes) }.getOrNull() }
            if (result.exceptionOrNull() is Cancelled) return@execute
            if (detached) {
                Work.ui.post {
                    val text = result.fold({ app.getString(R.string.saved_toast) }, Work::describe)
                    Toast.makeText(app, text, Toast.LENGTH_SHORT).show()
                }
            }
            onUi(mine) {
                bar.visibility = View.GONE
                result.fold({ (gif, uri) -> showGif(gif, uri, drawable, preset) }, {
                    info.text = Work.describe(it)
                    makeGif.visibility = View.VISIBLE
                })
            }
        }
    }

    private fun toGif(mp4: File, preset: SizePreset, mine: Int): Gif {
        val cancelled = { mine != job }
        val limitMs = if (clip.isGif) Double.MAX_VALUE else VIDEO_LIMIT_MS.toDouble()
        return ClipDecoder(
            mp4, File(folder(app), "frames.raw"), preset.maxSide, preset.maxFps, limitMs,
            { report(mine, 0.2f + it * 0.4f) }, cancelled,
        ).decode().use { frames ->
            GifMaker.make(frames, preset, { report(mine, 0.6f + it * 0.4f) }, cancelled)
        }
    }

    private fun showGif(gif: Gif, uri: Uri, drawable: Drawable?, preset: SizePreset) {
        gifUri = uri
        sendRow.visibility = View.VISIBLE
        if (drawable != null) {
            preview.setImageDrawable(drawable)
            (drawable as? AnimatedImageDrawable)?.start()
        }
        val size = readableSize(gif.bytes.size.toLong())
        info.text = if (gif.bytes.size <= preset.maxBytes) {
            app.getString(R.string.gif_saved, gif.width, gif.height, size)
        } else {
            app.getString(R.string.gif_saved_big, gif.width, gif.height, size)
        }
    }

    private fun saveOriginal() {
        saveMp4.isEnabled = false
        saveMp4.setText(R.string.mp4_saving)
        Work.net.execute {
            var shown = -1
            val result = runCatching {
                val mp4 = file(clip.bestUrl) {
                    val percent = (it * 100).toInt()
                    if (percent != shown) {
                        shown = percent
                        Work.ui.post { saveMp4.text = app.getString(R.string.mp4_progress, percent) }
                    }
                }
                Gallery.save(app, "$name.mp4", Gallery.MP4) { out -> mp4.inputStream().use { it.copyTo(out) } }
                    .also { if (clip.bestUrl != clip.smallUrl) mp4.delete() }
            }
            Work.ui.post {
                val text = result.fold({ app.getString(R.string.mp4_saved_toast) }, Work::describe)
                Toast.makeText(app, text, if (result.isSuccess) Toast.LENGTH_SHORT else Toast.LENGTH_LONG).show()
                mp4Uri = result.getOrNull()
                saveMp4.isEnabled = true
                saveMp4.setText(if (result.isSuccess) R.string.mp4_share else R.string.save_mp4)
            }
        }
    }

    private fun sendToQq(uri: Uri, mime: String) {
        if (Sharing.toQq(activity, uri, mime)) return
        Toast.makeText(app, R.string.no_qq, Toast.LENGTH_SHORT).show()
        Sharing.toOthers(activity, uri, mime)
    }

    private fun loadThumbnail() {
        val url = clip.thumbUrl ?: return
        Work.net.execute {
            val picture = runCatching { decode(Fetcher.bytes(url)) }.getOrNull() ?: return@execute
            Work.ui.post { if (!detached && gifUri == null) preview.setImageDrawable(picture) }
        }
    }

    /** 下载到缓存并修好格式；下载过的直接用。两个线程可能要同一个文件，所以排队。 */
    private fun file(url: String, progress: (Float) -> Unit): File = synchronized(this) {
        val file = File(folder(app), "${clip.id.filter(Char::isDigit)}_${url.hashCode().toUInt()}.mp4")
        if (!file.exists()) {
            val part = File(file.path + ".part")
            part.outputStream().use { Fetcher.download(url, it, progress) }
            Mp4Repair.repair(part)
            if (!part.renameTo(file)) throw IOException("rename failed")
        }
        file
    }

    private fun report(mine: Int, value: Float) = onUi(mine) { bar.progress = (value * 1000).toInt() }

    private fun onUi(mine: Int, block: () -> Unit) {
        Work.ui.post { if (mine == job && !detached) block() }
    }

    companion object {
        private const val VIDEO_LIMIT_MS = 15_000L
        private const val KEEP_MS = 24 * 3600_000L

        private fun decode(bytes: ByteArray): Drawable =
            ImageDecoder.decodeDrawable(ImageDecoder.createSource(ByteBuffer.wrap(bytes)))

        private fun readableSize(bytes: Long) =
            if (bytes < 1_000_000) "${maxOf(1, bytes / 1000)} KB" else "%.1f MB".format(bytes / 1e6)

        /** 下载的原片在缓存里留一天，换大小时不用重新下载。 */
        private fun folder(context: Context): File {
            val dir = File(context.cacheDir, "clips").apply { mkdirs() }
            val old = System.currentTimeMillis() - KEEP_MS
            dir.listFiles()?.filter { it.lastModified() < old }?.forEach { it.delete() }
            return dir
        }
    }
}
