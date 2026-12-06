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

    /**
     * Huawei sometimes switches third-party accessibility services off. With the
     * one-time WRITE_SECURE_SETTINGS grant, put Bob OS Shell back on. Returns true
     * when it turned it on.
     */
    fun revive(context: Context): Boolean {
        if (!com.bobos.shell.keyboard.KeyboardSetup.canWriteSecure(context)) return false
        if (shellEnabled(context) || ShellPrefs.userTurnedOff(context)) return false
        val cr = context.contentResolver
        val wanted = ComponentName(context, BobShellService::class.java).flattenToString()
        return runCatching {
            val now = Settings.Secure.getString(cr, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES).orEmpty()
            val list = now.split(':').filter { it.isNotBlank() } + wanted
            Settings.Secure.putString(cr, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES, list.joinToString(":"))
            Settings.Secure.putInt(cr, Settings.Secure.ACCESSIBILITY_ENABLED, 1)
        }.isSuccess
    }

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
