package cn.ianzb.hyperrefine.hook.systemui.statusbar

import android.content.res.ColorStateList
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import kotlin.math.ceil

internal data class MobileTypeRenderSpec(
    val text: String = "",
    val textSizePx: Float = 0f,
    val subscriptSizePx: Float = 0f,
    val subscriptDropPx: Float = 0f,
    val weight: Int = MobileTypePolicy.DEFAULT_FONT_WEIGHT,
)

internal enum class MobileTypeDrawableUpdate {
    NONE,
    REDRAW,
    RELAYOUT,
}

/** 独立状态栏网络类型文字：单/多字符按颜色与字重绘制，GA 末位 A 作为下标。 */
internal class MobileTypeTextDrawable(
    private val iconHeightPx: Int,
) : Drawable() {
    private val mainPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = Typeface.DEFAULT
        textAlign = Paint.Align.LEFT
    }
    private val subPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = Typeface.DEFAULT
        textAlign = Paint.Align.LEFT
    }
    private var spec = MobileTypeRenderSpec()
    private var tintList: ColorStateList? = null
    private var filter: ColorFilter? = null
    private var alphaValue = 255
    private var intrinsicWidth = 1
    private var appliedWeight = -1
    private var color = Color.WHITE

    fun update(newSpec: MobileTypeRenderSpec): MobileTypeDrawableUpdate {
        if (newSpec == spec) return MobileTypeDrawableUpdate.NONE
        val oldWidth = intrinsicWidth
        spec = newSpec
        if (newSpec.weight != appliedWeight) {
            appliedWeight = newSpec.weight
            val typeface = runCatching {
                Typeface.create(Typeface.DEFAULT, newSpec.weight.coerceIn(100, 900), false)
            }.getOrDefault(Typeface.DEFAULT)
            mainPaint.typeface = typeface
            subPaint.typeface = typeface
            applyVariation(mainPaint, newSpec.weight)
            applyVariation(subPaint, newSpec.weight)
        }
        mainPaint.textSize = newSpec.textSizePx.coerceAtLeast(1f)
        subPaint.textSize = newSpec.subscriptSizePx.coerceAtLeast(1f)
        val split = MobileTypePolicy.splitSubscript(newSpec.text)
        val width = if (split != null) {
            mainPaint.measureText(split.first) + subPaint.measureText(split.second)
        } else {
            mainPaint.measureText(newSpec.text)
        }
        intrinsicWidth = ceil(width).toInt().coerceAtLeast(1)
        invalidateSelf()
        return if (oldWidth != intrinsicWidth) {
            MobileTypeDrawableUpdate.RELAYOUT
        } else {
            MobileTypeDrawableUpdate.REDRAW
        }
    }

    override fun draw(canvas: Canvas) {
        val text = spec.text
        if (text.isEmpty()) return
        val stateColor = tintList?.getColorForState(state, color) ?: color
        val paintAlpha = (Color.alpha(stateColor) * alphaValue) / 255
        if (paintAlpha <= 0) return
        val paintColor = Color.argb(
            paintAlpha,
            Color.red(stateColor),
            Color.green(stateColor),
            Color.blue(stateColor),
        )
        mainPaint.color = paintColor
        subPaint.color = paintColor
        mainPaint.colorFilter = filter
        subPaint.colorFilter = filter

        val bounds = bounds
        val metrics = mainPaint.fontMetrics
        val split = MobileTypePolicy.splitSubscript(text)
        val baseline = if (split == null) {
            bounds.top + bounds.height() / 2f - (metrics.ascent + metrics.descent) / 2f
        } else {
            val subMetrics = subPaint.fontMetrics
            val top = minOf(metrics.ascent, spec.subscriptDropPx + subMetrics.ascent)
            val bottom = maxOf(metrics.descent, spec.subscriptDropPx + subMetrics.descent)
            bounds.top + bounds.height() / 2f - (top + bottom) / 2f
        }
        if (split == null) {
            canvas.drawText(text, bounds.left.toFloat(), baseline, mainPaint)
            return
        }
        val mainWidth = mainPaint.measureText(split.first)
        canvas.drawText(split.first, bounds.left.toFloat(), baseline, mainPaint)
        canvas.drawText(
            split.second,
            bounds.left + mainWidth,
            baseline + spec.subscriptDropPx,
            subPaint,
        )
    }

    override fun getIntrinsicWidth(): Int = intrinsicWidth

    override fun getIntrinsicHeight(): Int = iconHeightPx.coerceAtLeast(1)

    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT

    override fun setAlpha(alpha: Int) {
        val clamped = alpha.coerceIn(0, 255)
        if (alphaValue == clamped) return
        alphaValue = clamped
        invalidateSelf()
    }

    override fun getAlpha(): Int = alphaValue

    override fun setColorFilter(colorFilter: ColorFilter?) {
        if (filter === colorFilter) return
        filter = colorFilter
        mainPaint.colorFilter = colorFilter
        subPaint.colorFilter = colorFilter
        invalidateSelf()
    }

    override fun getColorFilter(): ColorFilter? = filter

    override fun setTintList(tint: ColorStateList?) {
        if (tintList === tint) return
        tintList = tint
        invalidateSelf()
    }

    override fun setTint(color: Int) {
        setTintList(ColorStateList.valueOf(color))
    }

    override fun isStateful(): Boolean = tintList?.isStateful == true

    override fun onStateChange(state: IntArray): Boolean {
        invalidateSelf()
        return false
    }

    override fun onBoundsChange(bounds: Rect) {
        invalidateSelf()
    }

    private fun applyVariation(paint: Paint, weight: Int) {
        runCatching { paint.fontVariationSettings = "'wght' $weight" }
    }
}
