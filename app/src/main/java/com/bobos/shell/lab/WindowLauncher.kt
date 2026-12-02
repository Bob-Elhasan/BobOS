package com.bobos.shell.lab

import android.app.ActivityOptions
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Rect
import android.provider.Settings
import org.lsposed.hiddenapibypass.HiddenApiBypass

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

    fun launchNormal(context: Context, app: AppEntry): Result<Unit> = runCatching {
        context.startActivity(intentFor(app))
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
        context.startActivity(
            intentFor(app).addFlags(Intent.FLAG_ACTIVITY_MULTIPLE_TASK),
            options.toBundle(),
        )
        if (modeSet.isSuccess) "Launch sent with windowing mode 5" else "Launch sent, but windowing mode call failed: ${modeSet.exceptionOrNull()?.message}"
    }

    /** Needs `adb shell pm grant com.bobos.shell android.permission.WRITE_SECURE_SETTINGS`. */
    fun enableFreeformSettings(context: Context): Result<Unit> = runCatching {
        val cr = context.contentResolver
        Settings.Global.putInt(cr, "enable_freeform_support", 1)
        Settings.Global.putInt(cr, "force_resizable_activities", 1)
    }
}
