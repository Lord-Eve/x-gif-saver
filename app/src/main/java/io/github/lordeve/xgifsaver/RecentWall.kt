package io.github.lordeve.xgifsaver

import android.app.Activity
import android.graphics.ImageDecoder
import android.graphics.drawable.Drawable
import android.net.Uri
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView

/** 首页纸面上最近存过的动图，分两列贴着；一张都没有时改为说明怎么用。 */
class RecentWall(private val activity: Activity, private val paper: View, private val onClick: (Uri) -> Unit) {
    private val title: TextView = paper.findViewById(R.id.paper_title)
    private val steps: View = paper.findViewById(R.id.steps)
    private val wall: View = paper.findViewById(R.id.wall)
    private val columns = listOf<LinearLayout>(paper.findViewById(R.id.wall_left), paper.findViewById(R.id.wall_right))
    private val stickers = ArrayList<StickerView>()
    private val gap = (7 * activity.resources.displayMetrics.density).toInt()
    private var turn = 0
    private var playing = true

    fun load() {
        val mine = ++turn
        val app = activity.applicationContext
        Work.net.execute {
            val uris = runCatching { Gallery.recentGifs(app, COUNT) }.getOrDefault(emptyList())
            Work.ui.post { if (mine == turn) show(uris.isNotEmpty()) }
            if (uris.isEmpty()) return@execute
            for ((i, uri) in uris.withIndex()) {
                if (mine != turn) return@execute
                val picture = runCatching { decodeSmall(uri) }.getOrNull() ?: continue
                Work.ui.post { if (mine == turn && !activity.isDestroyed) stick(uri, picture, i) }
            }
        }
    }

    fun hide() {
        turn++
        play(false)
        title.visibility = View.INVISIBLE
        steps.visibility = View.GONE
        wall.visibility = View.GONE
    }

    fun play(on: Boolean) {
        playing = on
        stickers.forEach { it.play(on) }
    }

    private fun show(any: Boolean) {
        stickers.clear()
        columns.forEach { it.removeAllViews() }
        playing = true
        title.visibility = View.VISIBLE
        title.setText(if (any) R.string.recent else R.string.steps)
        steps.visibility = if (any) View.GONE else View.VISIBLE
        wall.visibility = if (any) View.VISIBLE else View.GONE
    }

    private fun stick(uri: Uri, picture: Drawable, index: Int) {
        val sticker = StickerView(activity).apply {
            tilt = TILTS[index % TILTS.size]
            contentDescription = activity.getString(R.string.preview)
            setOnClickListener { onClick(uri) }
            show(picture)
            play(playing)
            alpha = 0f
            animate().alpha(1f).setDuration(200).start()
        }
        stickers += sticker
        val params = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        params.setMargins(gap, gap, gap, gap)
        columns[index % 2].addView(sticker, params)
    }

    /** 只要半个屏幕宽，按需缩小，十来张一起动也不吃力。 */
    private fun decodeSmall(uri: Uri): Drawable {
        val source = ImageDecoder.createSource(activity.contentResolver, uri)
        val wanted = activity.resources.displayMetrics.widthPixels / 2
        return ImageDecoder.decodeDrawable(source) { decoder, info, _ ->
            val sample = info.size.width / wanted
            if (sample > 1) decoder.setTargetSampleSize(sample)
        }
    }

    private companion object {
        const val COUNT = 12
        val TILTS = floatArrayOf(-2.6f, 2.2f, 1.8f, -2f, -1.4f, 2.8f)
    }
}
