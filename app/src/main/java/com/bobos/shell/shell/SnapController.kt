package com.bobos.shell.shell

import android.content.Context
import android.graphics.PixelFormat
import android.graphics.Rect
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.Gravity
import android.view.View
import android.view.WindowInsets
import android.view.WindowManager
import android.view.accessibility.AccessibilityWindowInfo
import com.bobos.shell.core.Snap
import com.bobos.shell.core.WindowLauncher
import com.bobos.shell.ui.Bob
import com.bobos.shell.ui.BobSurfaceDrawable
import com.bobos.shell.ui.BobTheme
import kotlin.math.abs

/**
 * Windows 11-style window snapping.
 *
 * Watches app window bounds (accessibility window events). While a window is
 * dragged past the left or right edge, an accent outline shows where it will
 * land; when the drag settles it snaps there. Snap Layouts open from a window's menu. Windows left partly off-screen are pulled back.
 * Moving and resizing go through Shizuku (`am task resize`).
 */
class SnapController(private val context: Context, private val flyout: SnapFlyout) {

    private enum class Zone { NONE, LEFT, RIGHT, TOP }

    private val wm = context.getSystemService(WindowManager::class.java)
    private val density = context.resources.displayMetrics.density
    private val handler = Handler(Looper.getMainLooper())
    private val last = HashMap<Int, Rect>()
    private var preview: View? = null
    private var previewZone = Zone.NONE
    private var pending: Rect? = null
    private var ignoreUntil = 0L

    private val settle = Runnable { pending?.let { onSettled(it) } }

    private fun screen(): Rect = wm.currentWindowMetrics.bounds

    private fun statusTop(): Int = wm.currentWindowMetrics.windowInsets.getInsets(WindowInsets.Type.statusBars()).top

    private fun zoneFor(r: Rect): Zone {
        val s = screen()
        val tol = (24 * density).toInt()
        return when {
            r.left < s.left - tol -> Zone.LEFT
            r.right > s.right + tol -> Zone.RIGHT
            r.top <= statusTop() + (4 * density).toInt() -> Zone.TOP
            else -> Zone.NONE
        }
    }

    private var imeShown = false

    fun onWindowsChanged(windows: List<AccessibilityWindowInfo>) {
        // The keyboard opening or closing makes Huawei move floating windows by itself.
        // Those moves are not the user dragging, so they must never snap or open anything.
        val ime = windows.any { it.type == AccessibilityWindowInfo.TYPE_INPUT_METHOD }
        if (ime != imeShown) {
            imeShown = ime
            ignoreUntil = maxOf(ignoreUntil, SystemClock.uptimeMillis() + 1_500)
        }
        if (ime || SystemClock.uptimeMillis() < ignoreUntil) {
            remember(windows)
            handler.removeCallbacks(settle)
            hidePreview()
            return
        }
        val s = screen()
        windows.filter { it.type == AccessibilityWindowInfo.TYPE_APPLICATION }.forEach { w ->
            val r = Rect().also { w.getBoundsInScreen(it) }
            // Full-screen apps are not windows.
            if (r.width() >= s.width() - 2 && r.height() >= s.height() - statusTop() - 2) return@forEach
            val prev = last[w.id]
            last[w.id] = r
            if (prev == null || prev == r) return@forEach
            val moved = abs(prev.width() - r.width()) < 4 && abs(prev.height() - r.height()) < 4
            if (!moved) return@forEach
            showPreview(zoneFor(r))
            pending = Rect(r)
            handler.removeCallbacks(settle)
            handler.postDelayed(settle, 450)
        }
    }

    /** Notes where windows are without reacting, so the next real drag compares against this. */
    private fun remember(windows: List<AccessibilityWindowInfo>) {
        windows.filter { it.type == AccessibilityWindowInfo.TYPE_APPLICATION }.forEach { w ->
            last[w.id] = Rect().also { w.getBoundsInScreen(it) }
        }
    }

    private fun onSettled(r: Rect) {
        val zone = previewZone
        hidePreview()
        if (!Privileged.ready) return
        Windows.list { tasks ->
            val task = tasks?.filter { it.visible && it.freeform }?.minByOrNull { t ->
                abs(t.bounds.left - r.left) + abs(t.bounds.top - r.top) + abs(t.bounds.width() - r.width())
            } ?: return@list
            when (zone) {
                Zone.LEFT -> apply(task, WindowLauncher.boundsFor(context, Snap.LEFT))
                Zone.RIGHT -> apply(task, WindowLauncher.boundsFor(context, Snap.RIGHT))
                // Windows near the top are normal (Huawei opens them there): no surprise popups.
                // Snap layouts open from the window's menu instead.
                Zone.TOP, Zone.NONE -> {
                    // Left somewhere on purpose: that is where this app's window lives now.
                    WindowMemory.save(context, task.packageName, task.bounds)
                    clampInside(task)
                }
            }
        }
    }

    /** Pull a window back so its title bar and most of it stay on screen. */
    private fun clampInside(task: TaskWindow) {
        val s = screen()
        val b = Rect(task.bounds)
        val top = statusTop()
        val bottomLimit = s.bottom - (24 * density).toInt()
        var dx = 0
        var dy = 0
        if (b.left < s.left) dx = s.left - b.left
        if (b.right > s.right) dx = s.right - b.right
        if (b.top < top) dy = top - b.top
        if (b.top > bottomLimit - (80 * density).toInt()) dy = bottomLimit - (80 * density).toInt() - b.top
        if (dx == 0 && dy == 0) return
        b.offset(dx, dy)
        apply(task, b)
    }

    fun apply(task: TaskWindow, bounds: Rect) {
        ignoreUntil = SystemClock.uptimeMillis() + 900
        Windows.resize(task.taskId, bounds)
    }

    // --------------------------------------------------------- preview

    private fun showPreview(zone: Zone) {
        if (zone == previewZone) return
        hidePreview()
        previewZone = zone
        if (zone == Zone.NONE || zone == Zone.TOP) return
        val target = WindowLauncher.boundsFor(context, if (zone == Zone.LEFT) Snap.LEFT else Snap.RIGHT)
        val v = View(context).apply {
            // A drop indicator, not a surface: the accent, see-through so the window under it stays visible.
            val palette = BobTheme.palette(context)
            val wash = (palette.primary and 0x00FFFFFF) or ((Bob.SCRIM_ALPHA * 255).toInt() shl 24)
            background = BobSurfaceDrawable(density, wash, palette.primary, Bob.Radius.LG)
            alpha = 0f
        }
        val lp = WindowManager.LayoutParams(
            target.width(), target.height(),
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = target.left
            y = target.top
        }
        runCatching {
            wm.addView(v, lp)
            v.animate().alpha(1f).setDuration(Bob.Motion.QUICK.toLong()).start()
            preview = v
        }
    }

    private fun hidePreview() {
        preview?.let { runCatching { wm.removeView(it) } }
        preview = null
        previewZone = Zone.NONE
    }

    fun release() {
        handler.removeCallbacksAndMessages(null)
        hidePreview()
        flyout.hide()
    }
}
