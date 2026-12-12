package com.bobos.pencil

import android.accessibilityservice.AccessibilityService
import android.content.Context
import android.content.Intent
import android.view.KeyEvent
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf

/** Everything the lab has noticed, kept only in memory. Nothing is saved or sent anywhere. */
data class KeyHit(val code: Int, val timeMs: Long)

object PencilLog {
    val lines = mutableStateListOf<String>()
    /** Every logged key press with when it arrived (uptime ms), so a recording window can ask what came in. */
    val hits = mutableStateListOf<KeyHit>()
    /** Key codes seen from the service: code to the name of the device that sent it. */
    val seenKeys = mutableStateMapOf<Int, String>()

    fun add(line: String) {
        lines.add(0, line)
        while (lines.size > 150) lines.removeAt(lines.lastIndex)
    }
}

/** What each trigger does. "none", "g:<global action id>" or "app:<package>". Saved on the tablet only. */
object Mappings {
    private fun prefs(c: Context) = c.getSharedPreferences("pencil_map", Context.MODE_PRIVATE)

    fun get(c: Context, keyCode: Int): String = prefs(c).getString("key.$keyCode", "none") ?: "none"

    /** The gesture a key was taught to be, like "Double-tap". Empty if never taught. */
    fun gesture(c: Context, keyCode: Int): String = prefs(c).getString("gesture.$keyCode", "") ?: ""

    fun setGesture(c: Context, keyCode: Int, name: String) {
        prefs(c).edit().putString("gesture.$keyCode", name).apply()
    }

    fun set(c: Context, keyCode: Int, action: String) {
        prefs(c).edit().putString("key.$keyCode", action).apply()
    }

    val globals: List<Pair<String, Int>> = listOf(
        "Back" to AccessibilityService.GLOBAL_ACTION_BACK,
        "Home" to AccessibilityService.GLOBAL_ACTION_HOME,
        "Recent apps" to AccessibilityService.GLOBAL_ACTION_RECENTS,
        "Notifications" to AccessibilityService.GLOBAL_ACTION_NOTIFICATIONS,
        "Quick settings" to AccessibilityService.GLOBAL_ACTION_QUICK_SETTINGS,
        "Screenshot" to AccessibilityService.GLOBAL_ACTION_TAKE_SCREENSHOT,
        "Lock screen" to AccessibilityService.GLOBAL_ACTION_LOCK_SCREEN,
        "Power menu" to AccessibilityService.GLOBAL_ACTION_POWER_DIALOG,
    )

    /** How "next/previous slide" is sent: "swipe" across the screen or "tap" on the left and right edges. */
    fun slideMode(c: Context): String = prefs(c).getString("slideMode", "swipe") ?: "swipe"

    fun setSlideMode(c: Context, mode: String) { prefs(c).edit().putString("slideMode", mode).apply() }

    val screenActions: List<Pair<String, String>> = listOf(
        "Next slide" to "slide:next",
        "Previous slide" to "slide:prev",
        "Scroll down" to "scroll:down",
        "Scroll up" to "scroll:up",
    )

    fun label(c: Context, action: String): String = when {
        action == "none" -> "Nothing"
        action.startsWith("slide:") || action.startsWith("scroll:") -> screenActions.firstOrNull { it.second == action }?.first ?: action
        action.startsWith("g:") -> globals.firstOrNull { "g:${it.second}" == action }?.first ?: action
        action.startsWith("app:") -> {
            val pkg = action.removePrefix("app:")
            try { "Open " + c.packageManager.getApplicationLabel(c.packageManager.getApplicationInfo(pkg, 0)) } catch (t: Throwable) { "Open $pkg" }
        }
        else -> action
    }

    /** Runs an action from inside the accessibility service. Returns false if there was nothing to run. */
    fun run(service: PencilService, action: String): Boolean = when {
        action.startsWith("slide:") -> { service.slide(action == "slide:next"); true }
        action.startsWith("scroll:") -> { service.scroll(action == "scroll:down"); true }
        action.startsWith("g:") -> service.performGlobalAction(action.removePrefix("g:").toInt())
        action.startsWith("app:") -> {
            val intent = service.packageManager.getLaunchIntentForPackage(action.removePrefix("app:"))
            if (intent != null) { service.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); true } else false
        }
        else -> false
    }
}

/** Typed characters are never logged: only keys that don't print anything (media, stylus, function keys). */
fun KeyEvent.isLoggable(): Boolean = unicodeChar == 0 && keyCode != KeyEvent.KEYCODE_UNKNOWN || keyCode == KeyEvent.KEYCODE_UNKNOWN && scanCode != 0

fun KeyEvent.describe(): String {
    val dev = device
    val name = dev?.name ?: "unknown device"
    val act = if (action == KeyEvent.ACTION_DOWN) "down" else "up"
    return "KEY ${KeyEvent.keyCodeToString(keyCode)} ($act) scan=$scanCode dev='$name' id=$deviceId src=0x${Integer.toHexString(source)}"
}

/** Mappings only fire for the pencil, so no other keyboard can trigger them by accident. */
fun KeyEvent.fromPencil(): Boolean = (device?.name ?: "").contains("pencil", ignoreCase = true)
