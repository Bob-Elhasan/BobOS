package com.bobos.shell.core

import android.app.ActivityOptions
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Rect
import android.provider.Settings
import org.lsposed.hiddenapibypass.HiddenApiBypass

/** Window positions for snap layouts and workspaces. */
enum class Snap(val label: String) {
    FULL("Full screen"),
    CENTER("Center window"),
    LEFT("Left half"),
    RIGHT("Right half"),
    LEFT_TWO_THIRDS("Left two-thirds"),
    RIGHT_THIRD("Right third"),
    LEFT_THIRD("Left third"),
    RIGHT_TWO_THIRDS("Right two-thirds"),
    TOP_LEFT("Top left"),
    TOP_RIGHT("Top right"),
    BOTTOM_LEFT("Bottom left"),
    BOTTOM_RIGHT("Bottom right"),
}

/** One launchable app. */
data class AppEntry(val label: String, val packageName: String, val activity: String)

/**
 * Launch modes Bob OS PC mode depends on. Freeform uses the same hidden
 * ActivityOptions call Taskbar uses (windowing mode 5).
 */
object WindowLauncher {

    private const val WINDOWING_MODE_FREEFORM = 5

    fun launchableApps(context: Context): List<AppEntry> {
        val pm = context.packageManager
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        return pm.queryIntentActivities(intent, PackageManager.MATCH_ALL)
            .map { AppEntry(it.loadLabel(pm).toString(), it.activityInfo.packageName, it.activityInfo.name) }
            .filter { it.packageName != context.packageName }
            .sortedBy { it.label.lowercase() }
    }

    private fun intentFor(app: AppEntry) = Intent(Intent.ACTION_MAIN)
        .addCategory(Intent.CATEGORY_LAUNCHER)
        .setClassName(app.packageName, app.activity)
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    fun launchNormal(context: Context, app: AppEntry): Result<Unit> =
        if (com.bobos.shell.home.Shortcuts.isShortcut(app.packageName)) {
            com.bobos.shell.home.Shortcuts.launch(context, app.packageName)
        } else {
            runCatching { context.startActivity(intentFor(app)) }
        }

    /** Opens the app next to the current one (split screen) if the system allows it. */
    fun launchAdjacent(context: Context, app: AppEntry): Result<Unit> = runCatching {
        context.startActivity(
            intentFor(app).addFlags(Intent.FLAG_ACTIVITY_LAUNCH_ADJACENT or Intent.FLAG_ACTIVITY_MULTIPLE_TASK),
        )
    }

    /** Opens the app in a resizable window, if AOSP freeform works on this firmware. */
    fun launchFreeform(context: Context, app: AppEntry, bounds: Rect): Result<String> = runCatching {
        val options = ActivityOptions.makeBasic()
        options.setLaunchBounds(bounds)
        val modeSet = runCatching {
            HiddenApiBypass.invoke(ActivityOptions::class.java, options, "setLaunchWindowingMode", WINDOWING_MODE_FREEFORM)
        }
        if (com.bobos.shell.home.Shortcuts.isShortcut(app.packageName)) {
            com.bobos.shell.home.Shortcuts.launch(context, app.packageName, options.toBundle()).getOrThrow()
        } else {
            // No MULTIPLE_TASK: an app that is already open comes forward instead of
            // getting a second copy that the overview then can not tell apart.
            context.startActivity(intentFor(app), options.toBundle())
        }
        if (modeSet.isSuccess) "Launch sent with windowing mode 5" else "Launch sent, but windowing mode call failed: ${modeSet.exceptionOrNull()?.message}"
    }

    /** Screen area for a snap position, inside the status bar and gesture bar, with 8 dp gaps. */
    fun boundsFor(context: Context, snap: Snap): Rect {
        val wm = context.getSystemService(android.view.WindowManager::class.java)
        val metrics = wm.currentWindowMetrics
        val b = metrics.bounds
        val insets = metrics.windowInsets.getInsets(
            android.view.WindowInsets.Type.statusBars() or android.view.WindowInsets.Type.systemGestures() or
                android.view.WindowInsets.Type.navigationBars(),
        )
        val gap = (8 * context.resources.displayMetrics.density).toInt()
        val l = b.left + gap
        val t = b.top + insets.top + gap
        val r = b.right - gap
        val bt = b.bottom - insets.bottom - gap
        val w = r - l
        val h = bt - t
        val midX = l + w / 2
        val midY = t + h / 2
        val third = w / 3
        val half = gap / 2
        return when (snap) {
            Snap.FULL -> Rect(l, t, r, bt)
            Snap.CENTER -> Rect(l + w / 8, t + h / 10, r - w / 8, bt - h / 10)
            Snap.LEFT -> Rect(l, t, midX - half, bt)
            Snap.RIGHT -> Rect(midX + half, t, r, bt)
            Snap.LEFT_TWO_THIRDS -> Rect(l, t, l + 2 * third - half, bt)
            Snap.RIGHT_THIRD -> Rect(l + 2 * third + half, t, r, bt)
            Snap.LEFT_THIRD -> Rect(l, t, l + third - half, bt)
            Snap.RIGHT_TWO_THIRDS -> Rect(l + third + half, t, r, bt)
            Snap.TOP_LEFT -> Rect(l, t, midX - half, midY - half)
            Snap.TOP_RIGHT -> Rect(midX + half, t, r, midY - half)
            Snap.BOTTOM_LEFT -> Rect(l, midY + half, midX - half, bt)
            Snap.BOTTOM_RIGHT -> Rect(midX + half, midY + half, r, bt)
        }
    }

    /** Where a snap position sits on screen, as fractions (left, top, right, bottom). */
    fun fraction(snap: Snap): FloatArray = when (snap) {
        Snap.FULL -> floatArrayOf(0f, 0f, 1f, 1f)
        Snap.CENTER -> floatArrayOf(0.125f, 0.1f, 0.875f, 0.9f)
        Snap.LEFT -> floatArrayOf(0f, 0f, 0.5f, 1f)
        Snap.RIGHT -> floatArrayOf(0.5f, 0f, 1f, 1f)
        Snap.LEFT_TWO_THIRDS -> floatArrayOf(0f, 0f, 0.667f, 1f)
        Snap.RIGHT_THIRD -> floatArrayOf(0.667f, 0f, 1f, 1f)
        Snap.LEFT_THIRD -> floatArrayOf(0f, 0f, 0.333f, 1f)
        Snap.RIGHT_TWO_THIRDS -> floatArrayOf(0.333f, 0f, 1f, 1f)
        Snap.TOP_LEFT -> floatArrayOf(0f, 0f, 0.5f, 0.5f)
        Snap.TOP_RIGHT -> floatArrayOf(0.5f, 0f, 1f, 0.5f)
        Snap.BOTTOM_LEFT -> floatArrayOf(0f, 0.5f, 0.5f, 1f)
        Snap.BOTTOM_RIGHT -> floatArrayOf(0.5f, 0.5f, 1f, 1f)
    }

    /** Opens an app at a snap position. FULL opens it normally. */
    fun launchSnapped(context: Context, app: AppEntry, snap: Snap): Result<String> =
        if (snap == Snap.FULL) launchNormal(context, app).map { "full screen" }
        else {
            // "In a window" means where this app's window was last left, if we know.
            val bounds = (if (snap == Snap.CENTER) com.bobos.shell.shell.WindowMemory.get(context, app.packageName) else null)
                ?: boundsFor(context, snap)
            launchFreeform(context, app, bounds)
        }

    /** Needs `adb shell pm grant com.bobos.shell android.permission.WRITE_SECURE_SETTINGS`. */
    fun enableFreeformSettings(context: Context): Result<Unit> = runCatching {
        val cr = context.contentResolver
        Settings.Global.putInt(cr, "enable_freeform_support", 1)
        Settings.Global.putInt(cr, "force_resizable_activities", 1)
    }
}
