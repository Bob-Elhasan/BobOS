package com.bobos.shell.home

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.util.LruCache
import androidx.core.graphics.drawable.toBitmap
import com.bobos.shell.lab.AppEntry

/** All launchable apps, with cached icons. */
object AppCatalog {

    private val icons = object : LruCache<String, Bitmap>(24 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap) = value.byteCount
    }

    @Volatile
    private var cached: List<AppEntry>? = null

    fun apps(context: Context, reload: Boolean = false): List<AppEntry> {
        if (!reload) cached?.let { return it }
        val pm = context.packageManager
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val list = pm.queryIntentActivities(intent, PackageManager.MATCH_ALL)
            .filter { it.activityInfo.packageName != context.packageName || it.activityInfo.name.endsWith("MainActivity") }
            .map { AppEntry(it.loadLabel(pm).toString(), it.activityInfo.packageName, it.activityInfo.name) }
            .distinctBy { it.packageName + "/" + it.activity }
            .plus(Shortcuts.asEntries(context))
            .sortedBy { it.label.lowercase() }
        cached = list
        return list
    }

    fun find(context: Context, pkg: String): AppEntry? = apps(context).firstOrNull { it.packageName == pkg }

    fun icon(context: Context, pkg: String, sizePx: Int = 144): Bitmap? {
        icons.get(pkg)?.let { return it }
        if (Shortcuts.isShortcut(pkg)) return Shortcuts.icon(context, pkg)?.also { icons.put(pkg, it) }
        return runCatching {
            context.packageManager.getApplicationIcon(pkg).toBitmap(sizePx, sizePx).also { icons.put(pkg, it) }
        }.getOrNull()
    }

    /** Fuzzy-ish search: prefix of any word first, then contains. */
    fun search(context: Context, query: String): List<AppEntry> {
        val q = query.trim().lowercase()
        if (q.isEmpty()) return apps(context)
        val all = apps(context)
        val starts = all.filter { app -> app.label.lowercase().split(' ', '-', '.').any { it.startsWith(q) } }
        val contains = all.filter { it !in starts && (it.label.lowercase().contains(q) || it.packageName.contains(q)) }
        return starts + contains
    }
}
