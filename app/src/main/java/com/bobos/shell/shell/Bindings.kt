package com.bobos.shell.shell

import android.accessibilityservice.AccessibilityService
import android.content.Context
import android.view.KeyEvent

/** An action Bob OS can run from a key or pen gesture, in any app. */
enum class ShellAction(val label: String, val globalAction: Int?) {
    NONE("Do nothing (pass through)", null),
    OPEN_BOB_OS("Open Bob OS", null),
    LAUNCHER("App launcher (search and open apps)", null),
    ASSISTANT("Assistant (Claude or Gemini)", null),
    TOGGLE_DOCK("Show or hide the dock", null),
    APP_SWITCHER("Bob OS app switcher", null),
    WINDOW_MENU("Snap layouts for the front window", null),
    SNAP_LEFT("Window to the left (again: third, two thirds)", null),
    SNAP_RIGHT("Window to the right (again: third, two thirds)", null),
    MAXIMIZE("Maximize or restore the window", null),
    CENTER_WINDOW("Center the window", null),
    CLOSE_WINDOW("Close the window", null),
    NEXT_DESKTOP("Next desktop", null),
    PREV_DESKTOP("Previous desktop", null),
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

    /** A learned shortcut: the code a key or pen gesture sends, its name and its action. */
    data class Learned(val code: Int, val name: String, val action: ShellAction)

    /** Every code that has a name or an action, plus the codes measured on this tablet. */
    fun learned(context: Context): List<Learned> {
        val p = context.getSharedPreferences(FILE, Context.MODE_PRIVATE)
        val codes = (p.all.keys.mapNotNull { k -> k.substringAfter("code:", "").toIntOrNull() ?: k.substringAfter("name:", "").toIntOrNull() } +
            measured.map { it.code }).distinct()
        return codes.map { Learned(it, name(context, it), get(context, it)) }.sortedBy { it.name }
    }

    fun name(context: Context, code: Int): String =
        context.getSharedPreferences(FILE, Context.MODE_PRIVATE).getString("name:$code", null) ?: friendlyName(code)

    fun setName(context: Context, code: Int, name: String) {
        context.getSharedPreferences(FILE, Context.MODE_PRIVATE).edit().putString("name:$code", name).apply()
    }

    fun forget(context: Context, code: Int) {
        context.getSharedPreferences(FILE, Context.MODE_PRIVATE).edit().remove("name:$code").remove("code:$code").apply()
    }

    /** Plain names; codes only as a last resort. */
    fun friendlyName(code: Int): String = when (code) {
        718 -> "Pen double-tap"
        791, 793, 794 -> "Pen gesture"
        745 -> "Huawei key"
        KeyEvent.KEYCODE_META_LEFT, KeyEvent.KEYCODE_META_RIGHT -> "Logo key"
        else -> KeyEvent.keyCodeToString(code).removePrefix("KEYCODE_").lowercase().replace('_', ' ').replaceFirstChar { it.uppercase() }
            .let { if (it.all { c -> c.isDigit() }) "Key $code" else it }
    }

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
