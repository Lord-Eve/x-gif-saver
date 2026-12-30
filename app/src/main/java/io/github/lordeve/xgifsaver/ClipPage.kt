package io.github.lordeve.xgifsaver

import android.app.Activity
import android.content.Context
import android.graphics.ImageDecoder
import android.graphics.drawable.Drawable
import android.net.Uri
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.AbsoluteSizeSpan
import android.text.style.TypefaceSpan
import android.graphics.Typeface
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.RadioButton
import android.widget.RadioGroup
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

/** 结果页：上面一张大贴纸，下面纸上是操作。 */
abstract class Page(protected val activity: Activity) {
    protected val app: Context = activity.applicationContext
    val view: ViewGroup = 
        activity.layoutInflater.inflate(R.layout.clip, activity.findViewById(R.id.pages), false) as ViewGroup
    val title: TextView = view.findViewById(R.id.title)
    val paper: View = view.findViewById(R.id.paper)
    protected val sticker: StickerView = view.findViewById(R.id.sticker)
    protected val info: TextView = view.findViewById(R.id.info)
    protected val bar: ProgressBar = view.findViewById(R.id.bar)
    protected val cat: ImageView = view.findViewById(R.id.cat)
    protected val sizes: RadioGroup = view.findViewById(R.id.sizes)
    protected val mainAction: Button = view.findViewById(R.id.main_action)
    protected val saveMp4: Button = view.findViewById(R.id.save_mp4)
    protected val sendOther: Button = view.findViewById(R.id.send_other)

    init {
        // 给下面的按钮留够地方，长图也不会把它们挤出屏幕。
        sticker.screenShare = 0.36f
    }

    abstract fun start()
    open fun onSizeChanged() = Unit
    open fun detach() = Unit

    /** 一条帖子有几段动图时，标题下面放“1 2 3”来切换。 */
    fun addTabs(count: Int, current: Int, select: (Int) -> Unit) {
        val row: LinearLayout = view.findViewById(R.id.tabs)
        val d = activity.resources.displayMetrics.density
        row.visibility = View.VISIBLE
        for (i in 0 until count) {
            row.addView(TextView(activity).apply {
                text = "%d".format(i + 1)
                contentDescription = activity.getString(R.string.clip_number, i + 1)
                textSize = 18f
                typeface = activity.resources.getFont(R.font.sticker)
                gravity = android.view.Gravity.CENTER
                isSelected = i == current
                setTextColor(activity.getColor(if (i == current) R.color.dark_button_ink else R.color.desk_ink))
                setBackgroundResource(if (i == current) R.drawable.button_dark else R.drawable.button_ghost)
                setOnClickListener { select(i) }
            }, LinearLayout.LayoutParams((56 * d).toInt(), (44 * d).toInt()).apply { marginEnd = (8 * d).toInt() })
        }
    }

    /** 从相册里读出动图贴上去；读好时如果已经有更新的，就不贴了。 */
    protected fun stick(uri: Uri, wanted: () -> Boolean = { true }) {
        Work.net.execute {
            val picture = runCatching {
                ImageDecoder.decodeDrawable(ImageDecoder.createSource(app.contentResolver, uri))
            }.getOrNull() ?: return@execute
            Work.ui.post {
                if (!wanted()) return@post
                sticker.show(picture)
                sticker.slap()
            }
        }
    }

    protected fun sendToQq(uri: Uri) {
        if (Sharing.toQq(activity, uri, Gallery.GIF)) return
        Toast.makeText(app, R.string.no_qq, Toast.LENGTH_SHORT).show()
        Sharing.toOthers(activity, uri, Gallery.GIF)
    }
}

/** 首页点开的旧贴纸，只能再发一次。 */
class SavedPage(activity: Activity, private val uri: Uri) : Page(activity) {
    override fun start() {
        title.setText(R.string.saved_title)
        cat.peek(R.drawable.cat_happy)
        sizes.visibility = View.GONE
        saveMp4.visibility = View.GONE
        mainAction.setOnClickListener { sendToQq(Gallery.current(uri)) }
        sendOther.setOnClickListener { Sharing.toOthers(activity, Gallery.current(uri), Gallery.GIF) }
        stick(Gallery.current(uri))
    }
}

/**
 * 帖子里的一段动图或视频。动图自动转 GIF 并存进相册；普通视频等用户选存 MP4 还是转 GIF。
 */
class ClipPage(
    private val main: MainActivity,
    private val clip: Clip,
    private val name: String,
    private val kept: Kept? = null,
) : Page(main) {
    /** 界面重建时带过去的进度；做好的不用再做一遍。 */
    class Kept(val gif: Uri?, val info: CharSequence, val mp4: Mp4, val gifWanted: Boolean)

    /** 保存 MP4 的进度，只在界面线程上用。界面重建后新旧两页共用一份，存到一半也能接着显示。 */
    class Mp4 {
        var uri: Uri? = null
        var saving = false
        var percent = 0
        var onChange = {}

        fun change(block: Mp4.() -> Unit) {
            block()
            onChange()
        }
    }

    private val presets = mapOf(
        R.id.size_small to SizePreset.SMALL,
        R.id.size_medium to SizePreset.MEDIUM,
        R.id.size_large to SizePreset.LARGE,
    )
    private var gifUri: Uri? = null
    private val mp4 = kept?.mp4 ?: Mp4()
    private var gifWanted = kept?.gifWanted ?: clip.isGif

    @Volatile private var job = 0
    @Volatile private var detached = false

    init {
        val names = listOf(R.string.size_small, R.string.size_medium, R.string.size_large)
        presets.entries.forEachIndexed { i, (id, preset) ->
            view.findViewById<RadioButton>(id).text =
                sizeLabel(app.getString(names[i]), app.getString(R.string.size_limit, preset.maxBytes / 1_000_000))
        }
        markSize()
        sizes.setOnCheckedChangeListener { _, id -> presets[id]?.let { main.preset = it } }
        mainAction.setOnClickListener {
            val uri = gifUri
            if (uri != null) sendToQq(uri) else convert()
        }
        sendOther.setOnClickListener { gifUri?.let { Sharing.toOthers(activity, it, Gallery.GIF) } }
        saveMp4.setOnClickListener { mp4.uri?.let { Sharing.toOthers(activity, it, Gallery.MP4) } ?: saveOriginal() }
    }

    override fun start() {
        mp4.onChange = ::showMp4
        showMp4()
        if (kept?.gif != null) {
            showDone(kept.gif, kept.info)
            stick(kept.gif) { gifUri == null || gifUri == kept.gif }
            return
        }
        loadThumbnail()
        if (gifWanted) convert() else offerVideo()
    }

    /** 没做完的停下来，由新界面接着做，免得同一张做两遍。 */
    fun keep(): Kept {
        job++
        return Kept(gifUri, info.text, mp4, gifWanted)
    }

    private fun offerVideo() {
        title.setText(R.string.video_title)
        cat.peek(R.drawable.cat_happy)
        mainAction.setText(R.string.make_gif)
        sendOther.visibility = View.GONE
        val seconds = ((clip.durationMs + 500) / 1000).toInt()
        info.text = if (clip.durationMs > VIDEO_LIMIT_MS) {
            app.getString(R.string.long_video, seconds, VIDEO_LIMIT_MS / 1000)
        } else {
            app.getString(R.string.short_video, seconds)
        }
    }

    override fun onSizeChanged() {
        markSize()
        if (gifWanted) convert()
    }

    private fun markSize() = sizes.check(presets.entries.first { it.value == main.preset }.key)

    /** 界面关掉后不再更新画面，但正在做的 GIF 会做完并存好。 */
    override fun detach() {
        detached = true
        sticker.play(false)
    }

    private fun convert() {
        val mine = ++job
        val preset = main.preset
        gifWanted = true
        gifUri = null
        title.setText(R.string.making_title)
        cat.peek(R.drawable.cat_busy)
        // 按钮先占着位置，做好了再亮起来，画面不会上下跳。
        mainAction.setText(R.string.send_qq)
        mainAction.isEnabled = false
        sendOther.visibility = View.VISIBLE
        sendOther.isEnabled = false
        bar.visibility = View.VISIBLE
        report(mine, R.string.downloading, 0f, 0f)
        Work.convert.execute {
            if (mine != job) return@execute
            val result = runCatching {
                val mp4 = file(clip.smallUrl) { report(mine, R.string.downloading, it, it * 0.2f) }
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
                mainAction.isEnabled = true
                result.fold({ (gif, uri) -> showGif(gif, uri, drawable, preset) }, {
                    title.setText(R.string.failed_title)
                    cat.peek(R.drawable.cat_sad)
                    info.text = Work.describe(it)
                    mainAction.setText(R.string.retry)
                    sendOther.visibility = View.GONE
                })
            }
        }
    }

    private fun toGif(mp4: File, preset: SizePreset, mine: Int): Gif {
        val cancelled = { mine != job }
        val limitMs = if (clip.isGif) Double.MAX_VALUE else VIDEO_LIMIT_MS.toDouble()
        return ClipDecoder(
            mp4, File(folder(app), "frames.raw"), preset.maxSide, preset.maxFps, limitMs,
            { report(mine, R.string.converting, it * 0.5f, 0.2f + it * 0.4f) }, cancelled,
        ).decode().use { frames ->
            GifMaker.make(frames, preset, { report(mine, R.string.converting, 0.5f + it * 0.5f, 0.6f + it * 0.4f) }, cancelled)
        }
    }

    private fun showGif(gif: Gif, uri: Uri, drawable: Drawable?, preset: SizePreset) {
        if (drawable != null) {
            sticker.show(drawable)
            sticker.slap()
        }
        val text = if (gif.bytes.size <= preset.maxBytes) R.string.gif_saved else R.string.gif_saved_big
        showDone(uri, app.getString(text, readableSize(gif.bytes.size)))
    }

    private fun showDone(uri: Uri, text: CharSequence) {
        gifUri = uri
        title.setText(R.string.done_title)
        cat.peek(R.drawable.cat_happy)
        sendOther.isEnabled = true
        info.text = text
    }

    private fun showMp4() {
        saveMp4.isEnabled = !mp4.saving
        saveMp4.text = when {
            mp4.uri != null -> app.getString(R.string.mp4_share)
            mp4.saving && mp4.percent > 0 -> app.getString(R.string.mp4_progress, mp4.percent)
            mp4.saving -> app.getString(R.string.mp4_saving)
            else -> app.getString(R.string.save_mp4)
        }
    }

    private fun saveOriginal() {
        mp4.change {
            saving = true
            percent = 0
        }
        Work.net.execute {
            var shown = -1
            val result = runCatching {
                val original = file(clip.bestUrl) {
                    val now = (it * 100).toInt()
                    if (now != shown) {
                        shown = now
                        Work.ui.post { mp4.change { percent = now } }
                    }
                }
                Gallery.save(app, "$name.mp4", Gallery.MP4) { out -> original.inputStream().use { it.copyTo(out) } }
                    .also { if (clip.bestUrl != clip.smallUrl) original.delete() }
            }
            Work.ui.post {
                val text = result.fold({ app.getString(R.string.mp4_saved_toast) }, Work::describe)
                Toast.makeText(app, text, if (result.isSuccess) Toast.LENGTH_SHORT else Toast.LENGTH_LONG).show()
                mp4.change {
                    saving = false
                    uri = result.getOrNull()
                }
            }
        }
    }

    private fun loadThumbnail() {
        val url = clip.thumbUrl ?: return
        Work.net.execute {
            val picture = runCatching { decode(Fetcher.bytes(url)) }.getOrNull() ?: return@execute
            Work.ui.post { if (!detached && gifUri == null) sticker.show(picture) }
        }
    }

    /** 下载到缓存并修好格式；下载过的直接用。两个线程可能要同一个文件，所以排队。 */
    private fun file(url: String, progress: (Float) -> Unit): File = synchronized(this) {
        val file = File(folder(app), "${clip.id.filter(Char::isDigit)}_${url.hashCode().toUInt()}.mp4")
        if (!file.exists()) {
            // 界面重建后，新旧两页可能同时在下同一个文件，各写各的临时文件。
            val part = File("${file.path}.${System.nanoTime()}.part")
            part.outputStream().use { Fetcher.download(url, it, progress) }
            Mp4Repair.repair(part)
            if (!part.renameTo(file)) throw IOException("rename failed")
        }
        file
    }

    /** 每一步各报各的百分比，进度条走总进度，重新压缩时也不倒退。 */
    private fun report(mine: Int, step: Int, part: Float, total: Float) {
        val percent = (part * 100).toInt()
        val shown = (total * 1000).toInt()
        onUi(mine) {
            if (shown < bar.progress && shown > 0) return@onUi
            bar.progress = shown
            info.text = app.getString(step, percent)
        }
    }

    private fun onUi(mine: Int, block: () -> Unit) {
        Work.ui.post { if (mine == job && !detached) block() }
    }

    companion object {
        private const val VIDEO_LIMIT_MS = 15_000L
        private const val KEEP_MS = 24 * 3600_000L

        private fun decode(bytes: ByteArray): Drawable =
            ImageDecoder.decodeDrawable(ImageDecoder.createSource(ByteBuffer.wrap(bytes)))

        private fun readableSize(bytes: Int) =
            if (bytes < 1_000_000) "${maxOf(1, bytes / 1000)} KB" else "%.1f MB".format(bytes / 1e6)

        /** 大字写档位，小字写上限；小字用系统字体，看得清。 */
        private fun sizeLabel(name: String, limit: String): CharSequence {
            val text = SpannableStringBuilder("$name\n$limit")
            val from = name.length + 1
            text.setSpan(AbsoluteSizeSpan(12, true), from, text.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            text.setSpan(TypefaceSpan(Typeface.DEFAULT), from, text.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            return text
        }

        /** 下载的原片在缓存里留一天，换大小时不用重新下载。 */
        private fun folder(context: Context): File {
            val dir = File(context.cacheDir, "clips").apply { mkdirs() }
            val old = System.currentTimeMillis() - KEEP_MS
            dir.listFiles()?.filter { it.lastModified() < old }?.forEach { it.delete() }
            return dir
        }
    }
}
