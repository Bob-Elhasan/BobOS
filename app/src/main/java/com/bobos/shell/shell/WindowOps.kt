package com.bobos.shell.shell

import android.content.Context
import android.graphics.Rect
import android.widget.Toast
import com.bobos.shell.core.Snap
import com.bobos.shell.core.WindowLauncher
import com.bobos.shell.home.AppCatalog
import kotlin.math.abs

/**
 * Remembers where each app's window was last left, so an app opened "in a
 * window" comes back the size and place you gave it.
 */
object WindowMemory {
    private const val FILE = "bob_windows"

    fun save(context: Context, pkg: String, r: Rect) {
        if (r.width() < 200 || r.height() < 200) return
        context.getSharedPreferences(FILE, Context.MODE_PRIVATE).edit()
            .putString(pkg, "${r.left},${r.top},${r.right},${r.bottom}").apply()
    }

    /** The remembered place, moved back on screen if the screen changed since. Null if none. */
    fun get(context: Context, pkg: String): Rect? {
        val parts = context.getSharedPreferences(FILE, Context.MODE_PRIVATE).getString(pkg, null)
            ?.split(',')?.mapNotNull { it.toIntOrNull() } ?: return null
        if (parts.size != 4) return null
        val area = WindowLauncher.boundsFor(context, Snap.FULL)
        val r = Rect(parts[0], parts[1], parts[2], parts[3])
        if (r.width() > area.width() || r.height() > area.height()) return null
        r.offset(
            (area.left - r.left).coerceAtLeast(0) + (area.right - r.right).coerceAtMost(0),
            (area.top - r.top).coerceAtLeast(0) + (area.bottom - r.bottom).coerceAtMost(0),
        )
        return r
    }

    fun forget(context: Context, pkg: String) {
        context.getSharedPreferences(FILE, Context.MODE_PRIVATE).edit().remove(pkg).apply()
    }
}

/**
 * Window commands for the front window: snap, maximize, center, close. They are
 * what the window shortcuts and the bindable actions run.
 */
object WindowOps {
    /** Where a window was before it was maximized, by task. */
    private val restore = HashMap<Int, Rect>()

    private fun near(a: Rect, b: Rect) =
        abs(a.left - b.left) < 24 && abs(a.top - b.top) < 24 && abs(a.right - b.right) < 24 && abs(a.bottom - b.bottom) < 24

    /**
     * Without Bob Power, Bob OS can't move a window that is already open, but it
     * can open the app again in the new place. Returns true when it did that.
     */
    private fun relaunchInstead(context: Context, foreground: String?, side: Snap): Boolean {
        if (Privileged.ready) return false
        val app = foreground?.takeIf { it != context.packageName }?.let { AppCatalog.find(context, it) }
        if (app == null) {
            Toast.makeText(context, "Open an app first.", Toast.LENGTH_SHORT).show()
            return true
        }
        WindowLauncher.launchSnapped(context, app, side)
        return true
    }

    /**
     * Closing without Bob Power: leave the app if it is in front, stop what it
     * runs in the background and take it off the bar. Android keeps its Recents
     * card; only Bob Power can remove that.
     */
    fun softClose(context: Context, pkg: String) {
        if (pkg == context.packageName) return
        val service = BobShellService.instance
        if (service?.foregroundPkg == pkg) service.performGlobalAction(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_HOME)
        RecentApps.forget(context, pkg)
        Thumbnails.forget(pkg)
        Desktops.forget(context, pkg)
        android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({
            runCatching { context.getSystemService(android.app.ActivityManager::class.java).killBackgroundProcesses(pkg) }
            service?.refreshStrip()
        }, 700)
    }

    /** The window the user is working in: the front visible one. Full-screen apps count when [fullToo]. */
    private fun front(tasks: List<TaskWindow>?, foreground: String?, fullToo: Boolean): TaskWindow? {
        val visible = tasks?.filter { it.visible } ?: return null
        return visible.firstOrNull { it.freeform && it.packageName == foreground }
            ?: visible.firstOrNull { it.freeform }
            ?: if (fullToo) visible.firstOrNull { it.packageName == foreground } else null
    }

    /**
     * Left and right cycle through half, a third and two thirds when pressed again,
     * so one key reaches every side layout.
     */
    fun snap(context: Context, foreground: String?, side: Snap) {
        if (relaunchInstead(context, foreground, side)) return
        Windows.list { tasks ->
            val w = front(tasks, foreground, fullToo = false)
            if (w == null) {
                // A full-screen app: open it again as a window in that place.
                val app = foreground?.let { AppCatalog.find(context, it) } ?: return@list
                WindowLauncher.launchSnapped(context, app, side)
                return@list
            }
            val cycle = when (side) {
                Snap.LEFT -> listOf(Snap.LEFT, Snap.LEFT_THIRD, Snap.LEFT_TWO_THIRDS)
                Snap.RIGHT -> listOf(Snap.RIGHT, Snap.RIGHT_THIRD, Snap.RIGHT_TWO_THIRDS)
                else -> listOf(side)
            }
            val at = cycle.indexOfFirst { near(w.bounds, WindowLauncher.boundsFor(context, it)) }
            val target = WindowLauncher.boundsFor(context, cycle[(at + 1) % cycle.size])
            restore.remove(w.taskId)
            Windows.resize(w.taskId, target)
        }
    }

    /** Fills the screen, or goes back to where the window was. */
    fun toggleMaximize(context: Context, foreground: String?) {
        if (relaunchInstead(context, foreground, Snap.FULL)) return
        Windows.list { tasks ->
            val w = front(tasks, foreground, fullToo = false) ?: return@list
            val full = WindowLauncher.boundsFor(context, Snap.FULL)
            val back = restore.remove(w.taskId)
            if (near(w.bounds, full)) {
                Windows.resize(w.taskId, back ?: WindowMemory.get(context, w.packageName) ?: WindowLauncher.boundsFor(context, Snap.CENTER))
            } else {
                restore[w.taskId] = Rect(w.bounds)
                Windows.resize(w.taskId, full)
            }
        }
    }

    fun center(context: Context, foreground: String?) {
        if (relaunchInstead(context, foreground, Snap.CENTER)) return
        Windows.list { tasks ->
            val w = front(tasks, foreground, fullToo = false) ?: return@list
            restore.remove(w.taskId)
            Windows.resize(w.taskId, WindowLauncher.boundsFor(context, Snap.CENTER))
        }
    }

    fun close(context: Context, foreground: String?) {
        if (!Privileged.ready) {
            foreground?.let { softClose(context, it) }
            return
        }
        Windows.list { tasks ->
            val w = front(tasks, foreground, fullToo = true) ?: return@list
            if (w.packageName == context.packageName) return@list
            restore.remove(w.taskId)
            Windows.close(w)
        }
    }
}
