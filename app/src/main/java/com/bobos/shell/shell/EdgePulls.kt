package com.bobos.shell.shell

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.PixelFormat
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowInsets
import android.view.WindowManager

/**
 * iPadOS-style pull-down zones over the status bar: the left third opens
 * Bob OS's Notification Center, the right third its Control Center. The
 * middle stays Huawei's, so Huawei's own shade is always reachable.
 */
class EdgePulls(private val context: Context, private val onPull: (PanelKind) -> Unit) {

    private val wm = context.getSystemService(WindowManager::class.java)
    private val density = context.resources.displayMetrics.density
    private val views = ArrayList<View>()

    fun show() {
        hide()
        add(Gravity.TOP or Gravity.START, PanelKind.NOTIFICATIONS)
        add(Gravity.TOP or Gravity.END, PanelKind.CONTROLS)
    }

    fun hide() {
        views.forEach { runCatching { wm.removeView(it) } }
        views.clear()
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun add(gravity: Int, kind: PanelKind) {
        val top = wm.currentWindowMetrics.windowInsets.getInsets(WindowInsets.Type.statusBars()).top
        val height = top.coerceAtLeast((24 * density).toInt())
        val v = View(context)
        var startY = 0f
        var fired = false
        v.setOnTouchListener { _, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    startY = e.rawY
                    fired = false
                }
                MotionEvent.ACTION_MOVE -> if (!fired && e.rawY - startY > 16 * density) {
                    fired = true
                    onPull(kind)
                }
                MotionEvent.ACTION_UP -> if (!fired) onPull(kind)
            }
            true
        }
        val lp = WindowManager.LayoutParams(
            (wm.currentWindowMetrics.bounds.width() * 0.33f).toInt(),
            height,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT,
        ).apply { this.gravity = gravity }
        runCatching {
            wm.addView(v, lp)
            views += v
        }
    }
}

/** Shell preferences. */
object ShellPrefs {
    private const val FILE = "bob_shell_prefs"

    /** Use Bob OS panels for notifications and controls (pull from the top corners). */
    fun bobPanels(context: Context) = context.getSharedPreferences(FILE, Context.MODE_PRIVATE).getBoolean("bob_panels", true)

    fun setBobPanels(context: Context, v: Boolean) =
        context.getSharedPreferences(FILE, Context.MODE_PRIVATE).edit().putBoolean("bob_panels", v).apply()

    /** Hide the status bar's clock, icons and notification icons (needs Shizuku). */
    fun hideStatusBar(context: Context) = context.getSharedPreferences(FILE, Context.MODE_PRIVATE).getBoolean("hide_status_bar", false)

    fun setHideStatusBar(context: Context, v: Boolean) =
        context.getSharedPreferences(FILE, Context.MODE_PRIVATE).edit().putBoolean("hide_status_bar", v).apply()

    /** Show the Bob OS overview when Huawei's recents screen opens (recents button). */
    fun replaceRecents(context: Context) = context.getSharedPreferences(FILE, Context.MODE_PRIVATE).getBoolean("replace_recents", true)

    fun setReplaceRecents(context: Context, v: Boolean) =
        context.getSharedPreferences(FILE, Context.MODE_PRIVATE).edit().putBoolean("replace_recents", v).apply()

    /** Bob OS bottom-edge gestures (dock, home, switcher, previous app). */
    fun bobGestures(context: Context) = context.getSharedPreferences(FILE, Context.MODE_PRIVATE).getBoolean("bob_gestures", true)

    fun setBobGestures(context: Context, v: Boolean) =
        context.getSharedPreferences(FILE, Context.MODE_PRIVATE).edit().putBoolean("bob_gestures", v).apply()
}
