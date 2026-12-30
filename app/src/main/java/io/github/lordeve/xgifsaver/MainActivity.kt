package io.github.lordeve.xgifsaver

import android.app.Activity
import android.content.ClipboardManager
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.View
import android.view.WindowInsets
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.window.OnBackInvokedCallback
import android.window.OnBackInvokedDispatcher
import io.github.lordeve.xgifsaver.core.Post
import io.github.lordeve.xgifsaver.core.SizePreset
import java.util.concurrent.Executors

/**
 * 唯一的界面。首页（粘贴链接、最近贴的）和结果页（每段动图一页）叠在一起，同时只显示一个。
 * 从 X 分享进来直接开始，按返回回到 X；从首页进结果页，按返回回首页。
 */
class MainActivity : Activity() {
    private lateinit var scroll: ScrollView
    private lateinit var home: View
    private lateinit var title: TextView
    private lateinit var hint: TextView
    private lateinit var buttons: View
    private lateinit var retry: View
    private lateinit var paste: TextView
    private lateinit var cat: ImageView
    private lateinit var paper: View
    private lateinit var pages: FrameLayout

    private val wall by lazy { RecentWall(this, paper, ::openSaved) }
    private val onSaved = { wall.refresh() }
    private val open = ArrayList<Page>()
    private val prefs by lazy { getSharedPreferences("settings", MODE_PRIVATE) }
    private var request = 0
    /** 正在找、没找到或已打开的那条分享文字；在首页时为空。 */
    private var lastText: String? = null
    private var backGoesHome = false
    private var backCallback: Any? = null
    private var post: Post? = null
    private var savedGif: Uri? = null
    private var selected = 0
    private var insetTop = 0
    private var insetBottom = 0

    var preset: SizePreset
        get() = SizePreset.entries.firstOrNull { it.name == prefs.getString("size", null) } ?: SizePreset.SMALL
        set(value) {
            if (value == preset) return
            prefs.edit().putString("size", value.name).apply()
            open.forEach { it.onSizeChanged() }
        }

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        setContentView(R.layout.main)
        scroll = findViewById(R.id.scroll)
        home = findViewById(R.id.home)
        title = findViewById(R.id.title)
        hint = findViewById(R.id.hint)
        buttons = findViewById(R.id.buttons)
        retry = findViewById(R.id.retry)
        paste = findViewById(R.id.paste)
        cat = findViewById(R.id.cat)
        paper = findViewById(R.id.paper)
        pages = findViewById(R.id.pages)
        drawBehindSystemBars()
        paste.setOnClickListener { pasteAndGo() }
        retry.setOnClickListener { load(lastText.orEmpty()) }
        Gallery.onSaved = onSaved
        val kept = lastNonConfigurationInstance as Kept?
        if (kept == null) {
            showHome()
            handle(intent)
        } else {
            restore(kept)
        }
    }

    /** 改了深浅色、字号或显示大小，系统会重建界面；重建前把正在看的内容交给新界面。 */
    override fun onRetainNonConfigurationInstance(): Any = Kept(
        lastText, backGoesHome, post, open.filterIsInstance<ClipPage>().map { it.keep() }, selected, savedGif,
    )

    private fun restore(kept: Kept) {
        when {
            kept.saved != null -> openSaved(kept.saved)
            kept.post != null -> {
                lastText = kept.text
                show(kept.post, kept.clips)
                select(kept.selected)
            }
            kept.text != null -> load(kept.text)
            else -> showHome()
        }
        setBackGoesHome(kept.backGoesHome)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handle(intent)
    }

    override fun onStart() {
        super.onStart()
        wall.play(true)
        wall.refresh()
    }

    override fun onStop() {
        wall.play(false)
        super.onStop()
    }

    override fun onDestroy() {
        open.forEach { it.detach() }
        if (Gallery.onSaved === onSaved) Gallery.onSaved = null
        super.onDestroy()
    }

    private fun handle(intent: Intent) {
        if (intent.action != Intent.ACTION_SEND) return
        setBackGoesHome(false)
        load(intent.getStringExtra(Intent.EXTRA_TEXT) ?: intent.getStringExtra(Intent.EXTRA_SUBJECT).orEmpty())
    }

    private fun pasteAndGo() {
        val clip = getSystemService(ClipboardManager::class.java).primaryClip
        val text = clip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(this)?.toString().orEmpty()
        setBackGoesHome(true)
        load(text)
    }

    private fun load(text: String) {
        val mine = ++request
        lastText = text
        showHeader(R.string.looking_title, getString(R.string.looking_hint), R.drawable.cat_busy)
        buttons.visibility = View.INVISIBLE
        wall.hide()
        Work.net.execute {
            val result = runCatching { Fetcher.post(text) }
            Work.ui.post {
                if (mine != request || isDestroyed) return@post
                result.fold(::show) { fail(Work.describe(it)) }
            }
        }
    }

    private fun show(post: Post, kept: List<ClipPage.Kept> = emptyList()) {
        if (post.clips.isEmpty()) return fail(getString(R.string.nothing_found))
        val many = post.clips.size > 1
        openPages(post.clips.mapIndexed { i, clip ->
            val name = "${post.author}_${post.id}${if (many) "_${i + 1}" else ""}"
            ClipPage(this, clip, name, kept.getOrNull(i))
        })
        this.post = post
    }

    private fun openSaved(uri: Uri) {
        setBackGoesHome(true)
        openPages(listOf(SavedPage(this, uri)))
        savedGif = uri
    }

    private fun openPages(list: List<Page>) {
        closePages()
        wall.hide()
        open += list
        for (page in list) {
            pages.addView(page.view)
            page.title.addTopMargin(insetTop)
            page.paper.addBottomPadding(insetBottom)
        }
        if (list.size > 1) list.forEachIndexed { i, page -> page.addTabs(list.size, i, ::select) }
        select(0)
        home.visibility = View.GONE
        pages.visibility = View.VISIBLE
        pages.alpha = 0f
        pages.animate().alpha(1f).setDuration(180).start()
        list.forEach { it.start() }
    }

    private fun select(index: Int) {
        selected = index
        open.forEachIndexed { i, page -> page.view.visibility = if (i == index) View.VISIBLE else View.GONE }
        scroll.scrollTo(0, 0)
    }

    private fun closePages() {
        open.forEach { it.detach() }
        open.clear()
        post = null
        savedGif = null
        pages.removeAllViews()
        pages.visibility = View.GONE
        home.visibility = View.VISIBLE
        scroll.scrollTo(0, 0)
    }

    private fun showHome() {
        lastText = null
        showHeader(R.string.home_title, getString(R.string.home_hint), R.drawable.cat_happy)
        retry.visibility = View.GONE
        paste.setText(R.string.paste)
        setBackGoesHome(false)
        wall.load()
    }

    private fun fail(message: String) {
        showHeader(R.string.failed_title, message, R.drawable.cat_sad)
        retry.visibility = View.VISIBLE
        paste.setText(R.string.paste_again)
        wall.load()
    }

    private fun showHeader(titleText: Int, hintText: String, face: Int) {
        closePages()
        title.setText(titleText)
        hint.text = hintText
        cat.peek(face)
        buttons.visibility = View.VISIBLE
    }

    private fun goHome() {
        request++
        showHome()
    }

    /** 安卓 13 起系统不再调用 onBackPressed，要单独登记；只在需要拦截时登记，其余交给系统。 */
    private fun setBackGoesHome(on: Boolean) {
        if (backGoesHome == on) return
        backGoesHome = on
        if (Build.VERSION.SDK_INT < 33) return
        if (on) {
            val callback = OnBackInvokedCallback { goHome() }
            backCallback = callback
            onBackInvokedDispatcher.registerOnBackInvokedCallback(OnBackInvokedDispatcher.PRIORITY_DEFAULT, callback)
        } else {
            onBackInvokedDispatcher.unregisterOnBackInvokedCallback(backCallback as OnBackInvokedCallback)
            backCallback = null
        }
    }

    @Suppress("DEPRECATION", "OVERRIDE_DEPRECATION", "GestureBackNavigation")
    override fun onBackPressed() {
        if (backGoesHome) goHome() else super.onBackPressed()
    }

    /** 黄底铺到状态栏后面，纸面铺到导航条后面，内容避开它们。 */
    @Suppress("DEPRECATION")
    private fun drawBehindSystemBars() {
        if (Build.VERSION.SDK_INT >= 30) {
            window.setDecorFitsSystemWindows(false)
        } else {
            window.decorView.systemUiVisibility = window.decorView.systemUiVisibility or
                View.SYSTEM_UI_FLAG_LAYOUT_STABLE or View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or
                View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
        }
        scroll.setOnApplyWindowInsetsListener { v, insets ->
            val top: Int
            val bottom: Int
            if (Build.VERSION.SDK_INT >= 30) {
                val bars = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
                v.setPadding(bars.left, 0, bars.right, 0)
                top = bars.top
                bottom = bars.bottom
            } else {
                v.setPadding(insets.systemWindowInsetLeft, 0, insets.systemWindowInsetRight, 0)
                top = insets.systemWindowInsetTop
                bottom = insets.systemWindowInsetBottom
            }
            title.addTopMargin(top - insetTop)
            paper.addBottomPadding(bottom - insetBottom)
            for (page in open) {
                page.title.addTopMargin(top - insetTop)
                page.paper.addBottomPadding(bottom - insetBottom)
            }
            insetTop = top
            insetBottom = bottom
            insets
        }
    }
}

/** 界面重建时要带过去的东西。 */
private class Kept(
    val text: String?,
    val backGoesHome: Boolean,
    val post: Post?,
    val clips: List<ClipPage.Kept>,
    val selected: Int,
    val saved: Uri?,
)

private fun View.addTopMargin(extra: Int) {
    val params = layoutParams as LinearLayout.LayoutParams
    params.topMargin += extra
    layoutParams = params
}

private fun View.addBottomPadding(extra: Int) =
    setPadding(paddingLeft, paddingTop, paddingRight, paddingBottom + extra)

/** 换一张脸，再从纸后面探出头来。 */
fun ImageView.peek(face: Int) {
    if (tag == face) return
    tag = face
    setImageResource(face)
    translationY = 46 * resources.displayMetrics.density
    animate().translationY(0f).setDuration(380)
        .setInterpolator(android.view.animation.OvershootInterpolator(1.6f)).start()
}

/** 后台线程：联网和转换分开，转换一次只做一个，免得抢 CPU 和内存。 */
object Work {
    val net = Executors.newFixedThreadPool(3)
    val convert = Executors.newSingleThreadExecutor()
    val ui = Handler(Looper.getMainLooper())

    fun describe(e: Throwable): String = when (e) {
        is UserError -> e.message!!
        is java.io.IOException -> "存不进手机，看看存储空间是不是满了。"
        else -> "转换出错了（${e.javaClass.simpleName}）。可以改存 MP4。"
    }
}
