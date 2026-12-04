package com.bobos.shell.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.drawable.Drawable
import android.view.View
import android.view.WindowManager
import org.lsposed.hiddenapibypass.HiddenApiBypass
import kotlin.math.PI
import kotlin.math.pow

/** Bob Glass tokens. Source of truth: docs/BOB-GLASS.md. */
object BobGlass {

    object Radius {
        // Material 3 shape scale.
        const val XS = 4f
        const val SM = 12f
        const val MD = 16f
        const val LG = 28f
        const val XL = 28f
    }

    /** A glass material. Tint is ARGB. Blur in dp. */
    data class Material(val name: String, val blurDp: Float, val tint: Int, val fallbackTint: Int, val shadowAlpha: Float)

    val clear = Material("Clear", 30f, 0x14FFFFFF, 0x66262A33, 0.18f)
    val regular = Material("Regular", 40f, 0x8C1C1F26.toInt(), 0xCC1C1F26.toInt(), 0.24f)
    val thick = Material("Thick", 50f, 0xBF14161B.toInt(), 0xF014161B.toInt(), 0.28f)
    val materials = listOf(clear, regular, thick)

    const val ACCENT = 0xFF3D8BFF.toInt()

    /** Apple-style spring (damping ratio + response) converted to Android stiffness. */
    data class Spring(val damping: Float, val responseSec: Float) {
        val stiffness: Float get() = (2 * PI / responseSec).pow(2).toFloat()
    }

    val springDefault = Spring(1f, 0.35f)
    val springSnappy = Spring(1f, 0.25f)
    val springMove = Spring(1f, 0.40f)
    val springMomentum = Spring(0.8f, 0.35f)
    val springSheet = Spring(0.8f, 0.30f)

    fun crossWindowBlurEnabled(context: Context): Boolean =
        context.getSystemService(WindowManager::class.java).isCrossWindowBlurEnabled

    /**
     * Blur only what's behind [view]'s own window, with rounded corners, the
     * way Window.setBackgroundBlurRadius does for activities. Overlay windows
     * have no Window object, so this calls the same hidden ViewRootImpl API.
     * Returns null when the firmware refuses.
     */
    fun backgroundBlurDrawable(view: View, radiusPx: Int, cornerPx: Float): Drawable? = runCatching {
        val root = HiddenApiBypass.invoke(View::class.java, view, "getViewRootImpl") ?: return null
        val d = HiddenApiBypass.invoke(root.javaClass, root, "createBackgroundBlurDrawable") as Drawable
        HiddenApiBypass.invoke(d.javaClass, d, "setBlurRadius", radiusPx)
        HiddenApiBypass.invoke(d.javaClass, d, "setCornerRadius", cornerPx)
        d
    }.getOrNull()
}

/**
 * Glass surface for classic Views and overlays: tint, specular sheen and rim
 * light (docs/BOB-GLASS.md section 4). Blur is supplied separately.
 */
class GlassDrawable(
    private val density: Float,
    var glassTint: Int,
    var cornerDp: Float,
) : Drawable() {

    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val sheen = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rim = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1f * density
    }
    private val rect = RectF()

    override fun draw(canvas: Canvas) {
        val b = bounds
        val r = cornerDp * density
        rect.set(b.left + 0.5f * density, b.top + 0.5f * density, b.right - 0.5f * density, b.bottom - 0.5f * density)

        fill.color = glassTint
        canvas.drawRoundRect(rect, r, r, fill)

        sheen.shader = LinearGradient(
            0f, b.top.toFloat(), 0f, b.top + b.height() * 0.4f,
            0x14FFFFFF, 0x00FFFFFF, Shader.TileMode.CLAMP,
        )
        canvas.drawRoundRect(rect, r, r, sheen)

        rim.shader = LinearGradient(
            b.left.toFloat(), b.top.toFloat(), b.right.toFloat(), b.bottom.toFloat(),
            0x66FFFFFF, 0x0FFFFFFF, Shader.TileMode.CLAMP,
        )
        canvas.drawRoundRect(rect, r, r, rim)
    }

    override fun setAlpha(alpha: Int) {
        fill.alpha = alpha
        invalidateSelf()
    }

    override fun setColorFilter(colorFilter: ColorFilter?) {
        fill.colorFilter = colorFilter
    }

    @Deprecated("Deprecated in Java")
    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
}
