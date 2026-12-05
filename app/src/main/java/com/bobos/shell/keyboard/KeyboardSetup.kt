package com.bobos.shell.keyboard

import android.Manifest
import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import android.provider.Settings
import com.bobos.shell.shell.Privileged

/**
 * Makes Bob Keyboard the keyboard you type with, in one tap, and lets the
 * on-screen keys show while Huawei's keyboard cover is attached.
 *
 * Android hides every on-screen keyboard while it thinks a physical one is
 * connected, unless "show_ime_with_hard_keyboard" is on, and Huawei reports
 * the keyboard cover as connected even folded behind the tablet.
 */
object KeyboardSetup {
    private const val SHOW_WITH_HARD_KEYBOARD = "show_ime_with_hard_keyboard"

    fun id(context: Context) = ComponentName(context, BobKeyboardService::class.java).flattenToShortString()

    /** Granted once over USB by the Bob Power script (`pm grant ... WRITE_SECURE_SETTINGS`). */
    fun canWriteSecure(context: Context) =
        context.checkSelfPermission(Manifest.permission.WRITE_SECURE_SETTINGS) == PackageManager.PERMISSION_GRANTED

    /** Can [makeDefault] work without sending you to Android's settings? */
    fun canDoItForYou(context: Context) = canWriteSecure(context) || Privileged.ready

    /** Turns Bob Keyboard on, selects it, and lets it show with the cover attached. True if it was sent. */
    fun makeDefault(context: Context): Boolean {
        val id = id(context)
        if (canWriteSecure(context)) {
            val done = runCatching {
                val cr = context.contentResolver
                val enabled = Settings.Secure.getString(cr, Settings.Secure.ENABLED_INPUT_METHODS).orEmpty()
                if (enabled.split(':').none { it.substringBefore(';') == id }) {
                    Settings.Secure.putString(cr, Settings.Secure.ENABLED_INPUT_METHODS, if (enabled.isBlank()) id else "$enabled:$id")
                }
                Settings.Secure.putString(cr, Settings.Secure.DEFAULT_INPUT_METHOD, id)
                Settings.Secure.putInt(cr, SHOW_WITH_HARD_KEYBOARD, 1)
            }.isSuccess
            if (done) return true
        }
        if (Privileged.ready) {
            Privileged.exec("ime enable $id; ime set $id; settings put secure $SHOW_WITH_HARD_KEYBOARD 1")
            return true
        }
        return false
    }

    /** Lets on-screen keyboards show while the cover is attached. Quietly does nothing without permission. */
    fun allowWithCover(context: Context) {
        val cr = context.contentResolver
        if (Settings.Secure.getInt(cr, SHOW_WITH_HARD_KEYBOARD, 0) == 1) return
        if (canWriteSecure(context)) {
            runCatching { Settings.Secure.putInt(cr, SHOW_WITH_HARD_KEYBOARD, 1) }
        } else if (Privileged.ready) {
            Privileged.exec("settings put secure $SHOW_WITH_HARD_KEYBOARD 1")
        }
    }
}
