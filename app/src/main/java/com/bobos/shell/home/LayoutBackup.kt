package com.bobos.shell.home

import android.appwidget.AppWidgetManager
import android.content.Context
import android.net.Uri
import org.json.JSONArray
import org.json.JSONObject

/**
 * Saves the whole home setup (desktop, folders, look, icons, names, hidden apps,
 * bar pins) to one file you keep, and loads it back. Widgets only come back on
 * the same install: Android ties each one to the home app that added it.
 */
object LayoutBackup {
    private val FILES = listOf("bob_home", "bob_dock", "bob_app_overrides")
    private const val FORMAT = 1

    fun export(c: Context, uri: Uri): Result<Unit> = runCatching {
        val root = JSONObject().put("bobos_layout", FORMAT)
        val prefs = JSONObject()
        FILES.forEach { f ->
            val o = JSONObject()
            c.getSharedPreferences(f, Context.MODE_PRIVATE).all.forEach { (k, v) ->
                val e = when (v) {
                    is Boolean -> JSONObject().put("t", "b").put("v", v)
                    is Int -> JSONObject().put("t", "i").put("v", v)
                    is Long -> JSONObject().put("t", "l").put("v", v)
                    is Float -> JSONObject().put("t", "f").put("v", v.toDouble())
                    is String -> JSONObject().put("t", "s").put("v", v)
                    is Set<*> -> JSONObject().put("t", "ss").put("v", JSONArray(v.map { it.toString() }))
                    else -> null
                }
                if (e != null) o.put(k, e)
            }
            prefs.put(f, o)
        }
        root.put("prefs", prefs)
        c.contentResolver.openOutputStream(uri, "wt")!!.use { it.write(root.toString(2).toByteArray()) }
    }

    /** Loads a saved file. Returns how many widgets could not come back. */
    fun import(c: Context, uri: Uri): Result<Int> = runCatching {
        val text = c.contentResolver.openInputStream(uri)!!.use { it.readBytes().decodeToString() }
        val root = JSONObject(text)
        require(root.optInt("bobos_layout") >= 1) { "That isn't a Bob OS layout file." }
        val prefs = root.getJSONObject("prefs")
        FILES.forEach { f ->
            val o = prefs.optJSONObject(f) ?: return@forEach
            val ed = c.getSharedPreferences(f, Context.MODE_PRIVATE).edit().clear()
            o.keys().forEach { k ->
                val e = o.getJSONObject(k)
                when (e.getString("t")) {
                    "b" -> ed.putBoolean(k, e.getBoolean("v"))
                    "i" -> ed.putInt(k, e.getInt("v"))
                    "l" -> ed.putLong(k, e.getLong("v"))
                    "f" -> ed.putFloat(k, e.getDouble("v").toFloat())
                    "s" -> ed.putString(k, e.getString("v"))
                    "ss" -> e.getJSONArray("v").let { a -> ed.putStringSet(k, (0 until a.length()).map { a.getString(it) }.toSet()) }
                }
            }
            ed.commit()
        }
        // Widgets from another install can't be bound here: drop them.
        val wm = AppWidgetManager.getInstance(c)
        val items = DesktopStore.load(c)
        val keep = items.filter { it !is DesktopItem.Widget || runCatching { wm.getAppWidgetInfo(it.id) }.getOrNull() != null }
        if (keep.size != items.size) DesktopStore.save(c, keep)
        AppCatalog.restyle(c)
        items.size - keep.size
    }
}
