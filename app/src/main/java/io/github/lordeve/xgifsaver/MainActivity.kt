package io.github.lordeve.xgifsaver

import android.app.Activity
import android.content.ClipboardManager
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.RadioGroup
import android.widget.TextView
import io.github.lordeve.xgifsaver.core.Post
import io.github.lordeve.xgifsaver.core.SizePreset
import java.util.concurrent.Executors

/** 唯一的界面：从 X 分享进来就直接开始，从桌面打开则可以粘贴链接。 */
class MainActivity : Activity() {
    private lateinit var link: EditText
    private lateinit var status: TextView
    private lateinit var busy: ProgressBar
    private lateinit var sizes: RadioGroup
    private lateinit var cards: LinearLayout

    private val shownCards = ArrayList<ClipCard>()
    private val prefs by lazy { getSharedPreferences("settings", MODE_PRIVATE) }
    private var request = 0

    private val presetIds = mapOf(
        R.id.size_small to SizePreset.SMALL,
        R.id.size_medium to SizePreset.MEDIUM,
        R.id.size_large to SizePreset.LARGE,
    )

    val preset: SizePreset get() = presetIds.getValue(sizes.checkedRadioButtonId)

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        setContentView(R.layout.main)
        link = findViewById(R.id.link)
        status = findViewById(R.id.status)
        busy = findViewById(R.id.busy)
        sizes = findViewById(R.id.sizes)
        cards = findViewById(R.id.cards)
        keepClearOfSystemBars(findViewById(R.id.root))

        val saved = prefs.getString("size", null)
        sizes.check(presetIds.entries.firstOrNull { it.value.name == saved }?.key ?: R.id.size_small)
        sizes.setOnCheckedChangeListener { _, _ ->
            prefs.edit().putString("size", preset.name).apply()
            shownCards.forEach { it.onSizeChanged() }
        }
        findViewById<View>(R.id.paste).setOnClickListener { pasteAndGo() }
        link.setOnEditorActionListener { _, action, _ ->
            (action == EditorInfo.IME_ACTION_GO).also { if (it) load(link.text.toString()) }
        }
        handle(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handle(intent)
    }

    override fun onDestroy() {
        shownCards.forEach { it.detach() }
        super.onDestroy()
    }

    private fun handle(intent: Intent) {
        if (intent.action != Intent.ACTION_SEND) return
        val text = intent.getStringExtra(Intent.EXTRA_TEXT) ?: intent.getStringExtra(Intent.EXTRA_SUBJECT).orEmpty()
        link.setText(text)
        load(text)
    }

    private fun pasteAndGo() {
        val clip = getSystemService(ClipboardManager::class.java).primaryClip
        val text = clip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(this)?.toString().orEmpty()
        if (text.isNotBlank()) link.setText(text)
        load(link.text.toString())
    }

    private fun load(text: String) {
        val mine = ++request
        getSystemService(InputMethodManager::class.java).hideSoftInputFromWindow(link.windowToken, 0)
        link.clearFocus()
        shownCards.forEach { it.detach() }
        shownCards.clear()
        cards.removeAllViews()
        busy.visibility = View.VISIBLE
        status.setText(R.string.looking_up)
        Work.net.execute {
            val result = runCatching { Fetcher.post(text) }
            Work.ui.post {
                if (mine != request || isDestroyed) return@post
                busy.visibility = View.GONE
                result.fold(::show) { status.text = Work.describe(it) }
            }
        }
    }

    private fun show(post: Post) {
        if (post.clips.isEmpty()) {
            status.setText(R.string.nothing_found)
            return
        }
        status.text = getString(R.string.found, post.author, post.clips.size)
        post.clips.forEachIndexed { i, clip ->
            val view = layoutInflater.inflate(R.layout.clip, cards, false)
            cards.addView(view)
            val suffix = if (post.clips.size > 1) "_${i + 1}" else ""
            shownCards += ClipCard(this, view as ViewGroup, clip, "${post.author}_${post.id}$suffix")
        }
        shownCards.forEach { it.start() }
    }

    private fun keepClearOfSystemBars(root: View) {
        val (l, t, r, b) = listOf(root.paddingLeft, root.paddingTop, root.paddingRight, root.paddingBottom)
        root.setOnApplyWindowInsetsListener { v, insets ->
            if (android.os.Build.VERSION.SDK_INT >= 30) {
                val bars = insets.getInsets(
                    WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout() or WindowInsets.Type.ime(),
                )
                v.setPadding(l + bars.left, t + bars.top, r + bars.right, b + bars.bottom)
            }
            insets
        }
    }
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
