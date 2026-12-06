package com.bobos.shell.shell

import android.content.Context
import android.provider.Settings

/**
 * Lets apps use the space under the status bar when it is hidden. Emptying the
 * bar's icons (cmd statusbar) leaves the bar itself in place, so apps still lay
 * out below it. Android's immersive policy hides the bar for every app instead;
 * a swipe down from the top shows it for a moment. Needs WRITE_SECURE_SETTINGS,
 * granted once from a computer or Bugjaeger. Some Android builds ignore the
 * policy: then only Bob OS's own screens go full height.
 */
object FullScreenApps {
    private const val KEY = "policy_control"
    private const val VALUE = "immersive.status=*"

    fun canApply(c: Context) = com.bobos.shell.keyboard.KeyboardSetup.canWriteSecure(c)

    fun apply(c: Context, hideStatus: Boolean) {
        if (!canApply(c)) return
        runCatching {
            val now = Settings.Global.getString(c.contentResolver, KEY)
            if (hideStatus && now != VALUE) Settings.Global.putString(c.contentResolver, KEY, VALUE)
            // Only clear what Bob OS set, never someone else's policy.
            if (!hideStatus && now == VALUE) Settings.Global.putString(c.contentResolver, KEY, null)
        }
    }

    /** Bob OS's own screens: hide the status bar for real when the setting is on. */
    fun applyTo(activity: android.app.Activity) {
        val hide = ShellPrefs.hideStatusBar(activity)
        val ctl = androidx.core.view.WindowCompat.getInsetsController(activity.window, activity.window.decorView)
        if (hide) {
            ctl.systemBarsBehavior = androidx.core.view.WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            ctl.hide(androidx.core.view.WindowInsetsCompat.Type.statusBars())
        } else {
            ctl.show(androidx.core.view.WindowInsetsCompat.Type.statusBars())
        }
    }
}
