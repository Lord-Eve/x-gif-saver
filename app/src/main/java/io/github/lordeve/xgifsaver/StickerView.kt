package io.github.lordeve.xgifsaver

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.drawable.AnimatedImageDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.InsetDrawable
import android.util.AttributeSet
import android.view.animation.OvershootInterpolator
import android.widget.FrameLayout
import android.widget.ImageView
import kotlin.math.min
import kotlin.math.roundToInt

/** 一张贴纸：白边、圆角、微微歪着，按图片比例决定大小。 */
class StickerView @JvmOverloads constructor(context: Context, attrs: AttributeSet? = null) : FrameLayout(context, attrs) {
    private val image = ImageView(context).apply {
        scaleType = ImageView.ScaleType.CENTER_CROP
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
    }
    private val edge = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = context.getColor(R.color.sticker) }
    private var ratio = 4f / 3

    /** 图片最高占屏幕高度的几成；0 表示按宽度排，用在首页的两列里。 */
    var screenShare = 0f

    /** 歪多少度。 */
    var tilt = -2f
        set(value) {
            field = value
            rotation = value
        }

    init {
        val d = resources.displayMetrics.density
        val border = (10 * d).roundToInt()
        addView(image)
        val card = GradientDrawable().apply {
            setColor(context.getColor(R.color.sticker))
            cornerRadius = 26 * d
        }
        background = InsetDrawable(card, 2)
        // 换背景会改掉内边距，所以放在后面设。
        setPadding(border, border, border, border)
        // 先正着画好再整张转过去，转歪以后边缘才是平滑的；四周空出两个像素也是为了这个。
        setLayerType(LAYER_TYPE_HARDWARE, null)
        elevation = 7 * d
        outlineSpotShadowColor = context.getColor(R.color.shadow)
        outlineAmbientShadowColor = context.getColor(R.color.shadow)
        rotation = tilt
    }

    val hasPicture: Boolean get() = image.drawable != null

    fun show(picture: Drawable) {
        image.setImageDrawable(picture)
        ratio = (picture.intrinsicWidth.toFloat() / picture.intrinsicHeight).coerceIn(0.4f, 3f)
        requestLayout()
        play(true)
    }

    fun play(on: Boolean) {
        val animation = image.drawable as? AnimatedImageDrawable ?: return
        if (on) animation.start() else animation.stop()
    }

    /** “啪”地贴上去。 */
    fun slap() {
        scaleX = 1.18f
        scaleY = 1.18f
        rotation = tilt + 7
        animate().scaleX(1f).scaleY(1f).rotation(tilt).setDuration(420)
            .setInterpolator(OvershootInterpolator(2.2f)).start()
    }

    override fun onMeasure(widthSpec: Int, heightSpec: Int) {
        val edges = paddingLeft + paddingRight
        val room = MeasureSpec.getSize(widthSpec) - edges
        // 首页小贴纸里太长的图裁掉一点，免得一张占满一列。
        val shape = if (screenShare > 0) ratio else ratio.coerceIn(0.75f, 1.6f)
        var w = room
        // 每次排版时现算，横竖屏切换后也对。
        if (screenShare > 0) w = min(room, (resources.displayMetrics.heightPixels * screenShare * shape).roundToInt())
        val h = (w / shape).roundToInt()
        image.measure(
            MeasureSpec.makeMeasureSpec(w, MeasureSpec.EXACTLY),
            MeasureSpec.makeMeasureSpec(h, MeasureSpec.EXACTLY),
        )
        setMeasuredDimension(w + edges, h + paddingTop + paddingBottom)
    }

    /** 白边画在图片上面，盖出圆角。 */
    override fun dispatchDraw(canvas: Canvas) {
        super.dispatchDraw(canvas)
        val d = resources.displayMetrics.density
        val outer = 2 * d
        val inner = 10.5f * d
        canvas.drawDoubleRoundRect(
            RectF(outer, outer, width - outer, height - outer), 24 * d, 24 * d,
            RectF(inner, inner, width - inner, height - inner), 16 * d, 16 * d, edge,
        )
    }
}
