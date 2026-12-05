package com.bobos.shell.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.RectF
import android.graphics.drawable.Drawable

/**
 * The one floating surface for classic Views (dock, bottom bar, flyouts):
 * a solid Material tonal fill with a hairline outline. Compose surfaces use
 * [BobPanel], which looks the same.
 */
class BobSurfaceDrawable(
    private val density: Float,
    var fillColor: Int,
    var strokeColor: Int,
    var cornerDp: Float = Bob.Radius.XL,
) : Drawable() {

    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = density
    }
    private val rect = RectF()

    override fun draw(canvas: Canvas) {
        val b = bounds
        val inset = density / 2f
        val r = cornerDp * density
        rect.set(b.left + inset, b.top + inset, b.right - inset, b.bottom - inset)
        fill.color = fillColor
        canvas.drawRoundRect(rect, r, r, fill)
        stroke.color = strokeColor
        canvas.drawRoundRect(rect, r, r, stroke)
    }

    override fun setAlpha(alpha: Int) {
        fill.alpha = alpha
        stroke.alpha = alpha
        invalidateSelf()
    }

    override fun setColorFilter(colorFilter: ColorFilter?) {
        fill.colorFilter = colorFilter
    }

    @Deprecated("Deprecated in Java")
    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT

    companion object {
        /** A floating surface in the current theme. */
        fun floating(context: Context, cornerDp: Float = Bob.Radius.XL): BobSurfaceDrawable {
            val p = BobTheme.palette(context)
            return BobSurfaceDrawable(context.resources.displayMetrics.density, p.surfaceContainer, p.outlineVariant, cornerDp)
        }
    }
}
