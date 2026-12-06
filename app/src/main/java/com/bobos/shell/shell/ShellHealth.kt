package com.bobos.shell.shell

import android.content.ComponentName
import android.content.Context
import android.provider.Settings

/**
 * Keeps the tablet sane when the shell is not there to do it.
 *
 * Huawei's power manager can kill the shell without warning. The shell may
 * have emptied the top status bar (its bottom bar shows that information
 * instead), and a dead shell can't hand it back, so anything else of Bob OS
 * that is still alive does it here.
 */
object ShellHealth {

    /** Is "Bob OS Shell" switched on in Accessibility settings? */
    fun shellEnabled(context: Context): Boolean {
        val wanted = ComponentName(context, BobShellService::class.java).flattenToString()
        val enabled = Settings.Secure.getString(context.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES).orEmpty()
        return enabled.split(':').any { it.equals(wanted, ignoreCase = true) }
    }

    /** Gives the status bar back to the system. Safe to call any time, from any thread. */
    fun restoreStatusBar(context: Context? = null) {
        context?.let { FullScreenApps.apply(it, false) }
        if (Privileged.ready) Privileged.exec("cmd statusbar send-disable-flag none")
    }

    /**
     * Call when a Bob OS screen comes to the front. If the shell is not
     * running (killed, switched off or paused), the status bar comes back.
     */
    fun check(context: Context) {
        val shellUp = BobShellService.running && !BobShellService.paused
        if (shellUp || !ShellPrefs.hideStatusBar(context)) return
        val app = context.applicationContext
        Thread {
            // The shell normally watches the helper; with the shell gone, look for it here.
            com.bobos.shell.power.BobPower.watch(app)
            com.bobos.shell.power.BobPower.refreshBlocking()
            restoreStatusBar(app)
        }.start()
    }
}
