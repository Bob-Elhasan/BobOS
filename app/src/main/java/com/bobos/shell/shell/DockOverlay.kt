package com.bobos.shell.shell

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.drawable.LayerDrawable
import android.view.Gravity
import android.view.MotionEvent
import android.view.WindowInsets
import android.view.WindowManager
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import com.bobos.shell.InputLog
import com.bobos.shell.lab.AppEntry
import com.bobos.shell.lab.WindowLauncher
import com.bobos.shell.ui.BobGlass
import com.bobos.shell.ui.GlassDrawable

/**
 * Test dock: a floating strip drawn over every app by the Bob OS Shell
 * accessibility service. Launching from here, instead of from a full-screen
 * Bob OS page, lets several freeform windows stay open at once.
 *
 * Tap an icon: open in a new window (cascaded). Long-press: open full screen.
 * Drag the handle to move the dock.
 */
class DockOverlay(private val context: Context) {

    private val wm = context.getSystemService(WindowManager::class.java)
    private val density = context.resources.displayMetrics.density
    private var root: LinearLayout? = null
    private var params: WindowManager.LayoutParams? = null
    private var cascade = 0

    val isShowing: Boolean get() = root != null

    fun show() {
        if (root != null) {
            refresh()
            return
        }
        val layout = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            val pad = (8 * density).toInt()
            setPadding(pad, pad, pad, pad)
        }
        val lp = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
            y = restingY()
        }
        root = layout
        params = lp
        populate(layout)
        wm.addView(layout, lp)
        applyGlass(layout)
    }

    /** Bob Glass "clear" material, with real blur when the firmware allows it. */
    private fun applyGlass(layout: LinearLayout) {
        val enabled = BobGlass.crossWindowBlurEnabled(context)
        val m = BobGlass.clear
        val glass = GlassDrawable(density, if (enabled) m.tint else m.fallbackTint, BobGlass.Radius.XL)
        layout.background = glass
        if (!enabled) return
        layout.post {
            BobGlass.backgroundBlurDrawable(layout, (m.blurDp * density).toInt(), BobGlass.Radius.XL * density)
                ?.let { layout.background = LayerDrawable(arrayOf(it, glass)) }
        }
    }

    /** Sits just above Huawei's gesture bar so it never steals the home swipe. */
    private fun restingY(): Int {
        val insets = wm.currentWindowMetrics.windowInsets.getInsets(
            WindowInsets.Type.systemGestures() or WindowInsets.Type.navigationBars(),
        )
        return insets.bottom + (10 * density).toInt()
    }

    /** After rotation: back to bottom center, above the gesture bar. */
    fun onDisplayChanged() {
        val p = params ?: return
        val r = root ?: return
        p.x = 0
        p.y = restingY()
        runCatching { wm.updateViewLayout(r, p) }
    }

    fun hide() {
        root?.let { runCatching { wm.removeView(it) } }
        root = null
    }

    fun refresh() {
        root?.let {
            it.removeAllViews()
            populate(it)
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun populate(layout: LinearLayout) {
        val size = (52 * density).toInt()
        val gap = (6 * density).toInt()

        // Drag handle.
        val handle = TextView(context).apply {
            text = "⠿"
            textSize = 22f
            setTextColor(0xFF8A94A3.toInt())
            setPadding(gap, 0, gap * 2, 0)
        }
        var startX = 0f
        var startY = 0f
        var originX = 0
        var originY = 0
        handle.setOnTouchListener { _, e ->
            val p = params ?: return@setOnTouchListener false
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    startX = e.rawX; startY = e.rawY; originX = p.x; originY = p.y
                }
                MotionEvent.ACTION_MOVE -> {
                    p.x = originX + (e.rawX - startX).toInt()
                    p.y = originY - (e.rawY - startY).toInt()
                    root?.let { wm.updateViewLayout(it, p) }
                }
            }
            true
        }
        layout.addView(handle)

        val pm = context.packageManager
        val apps = DockPins.load(context)
        if (apps.isEmpty()) {
            layout.addView(TextView(context).apply {
                text = "Pin apps in Window Lab"
                setTextColor(0xFFE8ECF2.toInt())
                setPadding(gap, 0, gap * 2, 0)
            })
        }
        apps.forEach { app ->
            val icon = ImageView(context).apply {
                runCatching { setImageDrawable(pm.getApplicationIcon(app.packageName)) }
                contentDescription = app.label
                layoutParams = LinearLayout.LayoutParams(size, size).apply { marginEnd = gap }
                setOnClickListener { openWindow(app) }
                setOnLongClickListener {
                    WindowLauncher.launchNormal(context, app)
                    true
                }
            }
            layout.addView(icon)
        }

        // Close button.
        layout.addView(TextView(context).apply {
            text = "✕"
            textSize = 18f
            setTextColor(0xFF8A94A3.toInt())
            setPadding(gap * 2, 0, gap, 0)
            setOnClickListener {
                DockPins.setDockEnabled(context, false)
                hide()
            }
        })
    }

    private fun openWindow(app: AppEntry) {
        val m = context.resources.displayMetrics
        val w = (m.widthPixels * 0.55f).toInt()
        val h = (m.heightPixels * 0.62f).toInt()
        val step = (48 * density).toInt()
        val left = (m.widthPixels * 0.08f).toInt() + (cascade % 6) * step
        val top = (m.heightPixels * 0.06f).toInt() + (cascade % 6) * step
        cascade++
        val result = WindowLauncher.launchFreeform(context, app, Rect(left, top, left + w, top + h))
        InputLog.add("DOCK ${app.label}: ${result.getOrElse { "failed: ${it.message}" }}")
        result.onFailure { Toast.makeText(context, "Couldn't open ${app.label}", Toast.LENGTH_SHORT).show() }
    }
}

/** Apps pinned to the test dock. */
object DockPins {
    private const val FILE = "bob_dock"
    private const val KEY = "pins"
    private const val ENABLED = "enabled"

    fun load(context: Context): List<AppEntry> =
        context.getSharedPreferences(FILE, Context.MODE_PRIVATE).getString(KEY, "")!!
            .split("\n").filter { it.isNotBlank() }.mapNotNull { line ->
                val parts = line.split("|")
                if (parts.size == 3) AppEntry(parts[0], parts[1], parts[2]) else null
            }

    fun isPinned(context: Context, app: AppEntry) = load(context).any { it.packageName == app.packageName }

    fun toggle(context: Context, app: AppEntry) {
        val current = load(context).toMutableList()
        if (current.removeAll { it.packageName == app.packageName }.not()) current += app
        context.getSharedPreferences(FILE, Context.MODE_PRIVATE).edit()
            .putString(KEY, current.joinToString("\n") { "${it.label}|${it.packageName}|${it.activity}" })
            .apply()
    }

    fun isDockEnabled(context: Context) =
        context.getSharedPreferences(FILE, Context.MODE_PRIVATE).getBoolean(ENABLED, false)

    fun setDockEnabled(context: Context, enabled: Boolean) {
        context.getSharedPreferences(FILE, Context.MODE_PRIVATE).edit().putBoolean(ENABLED, enabled).apply()
    }
}
