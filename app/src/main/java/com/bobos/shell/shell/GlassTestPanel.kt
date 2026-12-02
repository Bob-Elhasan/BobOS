package com.bobos.shell.shell

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.PixelFormat
import android.graphics.drawable.LayerDrawable
import android.view.Gravity
import android.view.MotionEvent
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import com.bobos.shell.InputLog
import com.bobos.shell.ui.BobGlass
import com.bobos.shell.ui.GlassDrawable

/** Settings the Design Lab sliders control. */
data class GlassTestSettings(
    val blurDp: Float = BobGlass.regular.blurDp,
    val tint: Int = BobGlass.regular.tint,
    val cornerDp: Float = BobGlass.Radius.LG,
    val mode: BlurMode = BlurMode.PANEL,
)

enum class BlurMode(val label: String) {
    PANEL("Blur behind panel only"),
    SCREEN("Blur whole screen behind"),
    NONE("No blur (fallback look)"),
}

/**
 * A glass sample panel drawn over every app, so blur, tint and rim can be
 * judged against real app content. Drag it anywhere.
 */
class GlassTestPanel(private val context: Context) {

    private val wm = context.getSystemService(WindowManager::class.java)
    private val density = context.resources.displayMetrics.density
    private var root: FrameLayout? = null
    private var params: WindowManager.LayoutParams? = null
    var settings = GlassTestSettings()
        private set

    val isShowing get() = root != null

    @SuppressLint("ClickableViewAccessibility", "SetTextI18n")
    fun show(newSettings: GlassTestSettings) {
        hide()
        settings = newSettings
        val panel = FrameLayout(context)
        val content = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            val pad = (20 * density).toInt()
            setPadding(pad, pad, pad, pad)
            addView(TextView(context).apply {
                text = "Bob Glass"
                textSize = 22f
                setTextColor(0xF5FFFFFF.toInt())
                paint.isFakeBoldText = true
            })
            addView(TextView(context).apply {
                text = "${settings.mode.label}\nBlur ${settings.blurDp.toInt()} dp · tint alpha ${(settings.tint ushr 24) * 100 / 255}%\nDrag me over different apps."
                textSize = 14f
                setTextColor(0xA3FFFFFF.toInt())
            })
            addView(TextView(context).apply {
                text = "Close"
                textSize = 15f
                setTextColor(BobGlass.ACCENT)
                setPadding(0, (14 * density).toInt(), 0, 0)
                setOnClickListener { hide() }
            })
        }
        panel.addView(content)

        val lp = WindowManager.LayoutParams(
            (420 * density).toInt(),
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
            y = (80 * density).toInt()
            if (settings.mode == BlurMode.SCREEN) {
                flags = flags or WindowManager.LayoutParams.FLAG_BLUR_BEHIND
                blurBehindRadius = (settings.blurDp * density).toInt()
            }
        }

        var startX = 0f
        var startY = 0f
        var ox = 0
        var oy = 0
        panel.setOnTouchListener { _, e ->
            val p = params ?: return@setOnTouchListener false
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> { startX = e.rawX; startY = e.rawY; ox = p.x; oy = p.y }
                MotionEvent.ACTION_MOVE -> {
                    p.x = ox + (e.rawX - startX).toInt()
                    p.y = oy + (e.rawY - startY).toInt()
                    root?.let { wm.updateViewLayout(it, p) }
                }
            }
            true
        }

        root = panel
        params = lp
        wm.addView(panel, lp)

        val enabled = BobGlass.crossWindowBlurEnabled(context)
        val tint = if (settings.mode == BlurMode.NONE || !enabled) {
            // Fallback: raise opacity so it still reads as glass without blur.
            val a = ((settings.tint ushr 24) + 64).coerceAtMost(240)
            (a shl 24) or (settings.tint and 0x00FFFFFF)
        } else {
            settings.tint
        }
        val glass = GlassDrawable(density, tint, settings.cornerDp)
        panel.post {
            val blur = if (settings.mode == BlurMode.PANEL && enabled) {
                BobGlass.backgroundBlurDrawable(panel, (settings.blurDp * density).toInt(), settings.cornerDp * density)
            } else {
                null
            }
            panel.background = if (blur != null) LayerDrawable(arrayOf(blur, glass)) else glass
            InputLog.add(
                "GLASS mode=${settings.mode} crossWindowBlur=$enabled panelBlur=${blur != null} blur=${settings.blurDp}dp",
            )
        }
    }

    fun hide() {
        root?.let { runCatching { wm.removeView(it) } }
        root = null
    }
}
