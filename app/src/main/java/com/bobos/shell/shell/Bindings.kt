package com.bobos.shell.shell

import android.accessibilityservice.AccessibilityService
import android.content.Context
import android.view.KeyEvent

/** An action Bob OS can run from a key or pen gesture, in any app. */
enum class ShellAction(val label: String, val globalAction: Int?) {
    NONE("Do nothing (pass through)", null),
    OPEN_BOB_OS("Open Bob OS", null),
    TOGGLE_DOCK("Show or hide the dock", null),
    APP_SWITCHER("Bob OS app switcher", null),
    WINDOW_MENU("Snap layouts for the front window", null),
    RECENTS("Recent apps (Huawei)", AccessibilityService.GLOBAL_ACTION_RECENTS),
    HOME("Home", AccessibilityService.GLOBAL_ACTION_HOME),
    BACK("Back", AccessibilityService.GLOBAL_ACTION_BACK),
    NOTIFICATIONS("Notification panel", AccessibilityService.GLOBAL_ACTION_NOTIFICATIONS),
    QUICK_SETTINGS("Quick settings", AccessibilityService.GLOBAL_ACTION_QUICK_SETTINGS),
    SCREENSHOT("Screenshot", AccessibilityService.GLOBAL_ACTION_TAKE_SCREENSHOT),
    SPLIT_SCREEN("Toggle split screen", AccessibilityService.GLOBAL_ACTION_TOGGLE_SPLIT_SCREEN),
    LOCK("Lock screen", AccessibilityService.GLOBAL_ACTION_LOCK_SCREEN),
    POWER_MENU("Power menu", AccessibilityService.GLOBAL_ACTION_POWER_DIALOG),
}

/** A key code worth binding, with what we know about it. */
data class KnownCode(val code: Int, val source: String, val label: String)

object Bindings {
    private const val FILE = "bob_bindings"

    /** Codes measured on SLG-W09 (see docs/research/device-measurements.md). */
    val measured = listOf(
        KnownCode(718, "M-Pencil Pro", "Pen code 718 (scan 190), likely double-tap"),
        KnownCode(791, "M-Pencil Pro", "Pen code 791 (scan 753)"),
        KnownCode(793, "M-Pencil Pro", "Pen code 793 (scan 755)"),
        KnownCode(794, "M-Pencil Pro", "Pen code 794 (scan 756)"),
        KnownCode(745, "Magnetic Keyboard", "Huawei key 745 (scan 204)"),
    )

    fun get(context: Context, code: Int): ShellAction {
        val name = context.getSharedPreferences(FILE, Context.MODE_PRIVATE).getString("code:$code", null)
        return ShellAction.entries.firstOrNull { it.name == name } ?: ShellAction.NONE
    }

    fun set(context: Context, code: Int, action: ShellAction) {
        context.getSharedPreferences(FILE, Context.MODE_PRIVATE).edit().putString("code:$code", action.name).apply()
    }

    /** Readable name for any key code, including Huawei's unnamed ones. */
    fun describe(code: Int): String {
        measured.firstOrNull { it.code == code }?.let { return it.label }
        val name = KeyEvent.keyCodeToString(code)
        return if (name.startsWith("KEYCODE_")) name.removePrefix("KEYCODE_") else "Unknown code $code"
    }
}
