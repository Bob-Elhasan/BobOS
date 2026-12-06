package com.bobos.shell.shell

import android.content.Context
import com.bobos.shell.core.AppEntry

/** How the bottom bar behaves while an app is open (on Home it is always the full bar). */
enum class BarInApps(val label: String) {
    HIDDEN("Auto-hide"),
    COMPACT("Slim"),
    FULL("Full"),
}

/** The bottom bar's settings and the apps pinned to it. */
object DockPins {
    private const val FILE = "bob_dock"
    private const val KEY = "pins"
    private const val ENABLED = "enabled"
    private const val IN_APPS = "bar_in_apps_v2"
    private const val WINDOWS = "open_in_window"

    /** Told (main thread) when pins change, so the bar redraws. */
    @Volatile
    var onChanged: (() -> Unit)? = null

    private fun prefs(c: Context) = c.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    fun load(context: Context): List<AppEntry> =
        prefs(context).getString(KEY, "")!!
            .split("\n").filter { it.isNotBlank() }.mapNotNull { line ->
                val parts = line.split("|")
                if (parts.size == 3) AppEntry(parts[0], parts[1], parts[2]) else null
            }

    private fun save(context: Context, list: List<AppEntry>) {
        prefs(context).edit()
            .putString(KEY, list.joinToString("\n") { "${it.label}|${it.packageName}|${it.activity}" })
            .apply()
        onChanged?.invoke()
    }

    fun isPinned(context: Context, app: AppEntry) = load(context).any { it.packageName == app.packageName }

    fun toggle(context: Context, app: AppEntry) {
        val current = load(context).toMutableList()
        if (current.removeAll { it.packageName == app.packageName }.not()) current += app
        save(context, current)
    }

    /** Moves a pinned app one place left (-1) or right (+1). */
    fun move(context: Context, app: AppEntry, by: Int) {
        val list = load(context).toMutableList()
        val i = list.indexOfFirst { it.packageName == app.packageName }
        if (i < 0) return
        val j = (i + by).coerceIn(0, list.lastIndex)
        if (i == j) return
        list.add(j, list.removeAt(i))
        save(context, list)
    }

    /** The bottom bar on or off. */
    fun isDockEnabled(context: Context) = prefs(context).getBoolean(ENABLED, true)

    fun setDockEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(ENABLED, enabled).apply()
    }

    /** Default: slim over apps, so it covers as little of them as possible. */
    fun inApps(context: Context): BarInApps {
        val name = prefs(context).getString(IN_APPS, null)
        return BarInApps.entries.firstOrNull { it.name == name } ?: BarInApps.HIDDEN
    }

    fun setInApps(context: Context, mode: BarInApps) {
        prefs(context).edit().putString(IN_APPS, mode.name).apply()
    }

    /** Back to the default look; pinned apps stay. */
    fun resetLook(context: Context) {
        prefs(context).edit().remove(IN_APPS).remove(WINDOWS).apply()
    }

    /** Default: full screen. Long-press opens the menu with the other way. */
    fun opensInWindow(context: Context) = prefs(context).getBoolean(WINDOWS, false)

    fun setOpensInWindow(context: Context, value: Boolean) {
        prefs(context).edit().putBoolean(WINDOWS, value).apply()
    }
}
