package com.bobos.shell.core

import android.content.SharedPreferences
import org.json.JSONArray
import org.json.JSONObject

/**
 * Reading saved lists without ever losing them.
 *
 * Saved layouts (workspaces, widgets, shortcuts, desktops) are JSON lists.
 * Each entry is read on its own, so one entry Bob OS can't read (an older
 * format, a renamed value) is skipped and the rest stay. If the whole text is
 * unreadable it is copied aside under "<key>.unreadable" before anything can
 * save over it.
 */
object SafeJson {

    fun array(prefs: SharedPreferences, key: String): JSONArray {
        val text = prefs.getString(key, null) ?: return JSONArray()
        return runCatching { JSONArray(text) }.getOrElse {
            if (text.isNotBlank()) prefs.edit().putString("$key.unreadable", text).apply()
            JSONArray()
        }
    }

    /** Maps every object in the list; entries that fail are left out, never fatal. */
    inline fun <T : Any> JSONArray.mapObjects(read: (JSONObject) -> T?): List<T> {
        val out = ArrayList<T>(length())
        for (i in 0 until length()) {
            val o = optJSONObject(i) ?: continue
            runCatching { read(o) }.getOrNull()?.let { out += it }
        }
        return out
    }
}
