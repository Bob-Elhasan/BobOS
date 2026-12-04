package com.bobos.shell.home

import android.app.Activity
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.LauncherApps
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Bundle
import android.os.Process
import android.widget.Toast
import androidx.core.graphics.drawable.toBitmap
import com.bobos.shell.lab.AppEntry
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * Home screen shortcuts that apps ask the launcher to add, such as GBox's
 * Gmail, Drive and Docs. They behave like apps everywhere in Bob OS: home,
 * All apps, search, dock, windows and workspaces.
 *
 * Inside Bob OS a shortcut is an [AppEntry] whose packageName is
 * "shortcut:<key>".
 */
object Shortcuts {
    const val PREFIX = "shortcut:"
    private const val FILE = "bob_shortcuts"
    private const val KEY = "items"

    /** owner = app that made it; shortcutId for pinned shortcuts, intentUri for legacy ones. */
    data class Item(val key: String, val label: String, val owner: String, val shortcutId: String?, val intentUri: String?)

    fun isShortcut(pkg: String) = pkg.startsWith(PREFIX)

    fun all(context: Context): List<Item> = runCatching {
        val arr = JSONArray(context.getSharedPreferences(FILE, Context.MODE_PRIVATE).getString(KEY, "[]"))
        (0 until arr.length()).map { i ->
            val o = arr.getJSONObject(i)
            Item(o.getString("key"), o.getString("label"), o.getString("owner"), o.optString("sid").ifBlank { null }, o.optString("uri").ifBlank { null })
        }
    }.getOrDefault(emptyList())

    private fun save(context: Context, list: List<Item>) {
        val arr = JSONArray()
        list.forEach {
            arr.put(JSONObject().put("key", it.key).put("label", it.label).put("owner", it.owner).put("sid", it.shortcutId ?: "").put("uri", it.intentUri ?: ""))
        }
        context.getSharedPreferences(FILE, Context.MODE_PRIVATE).edit().putString(KEY, arr.toString()).apply()
    }

    fun asEntries(context: Context): List<AppEntry> = all(context).map { AppEntry(it.label, PREFIX + it.key, "") }

    fun find(context: Context, pkg: String): Item? = all(context).firstOrNull { PREFIX + it.key == pkg }

    private fun iconFile(context: Context, key: String) = File(File(context.filesDir, "shortcut_icons").apply { mkdirs() }, "$key.png")

    fun icon(context: Context, pkg: String): Bitmap? {
        val f = iconFile(context, pkg.removePrefix(PREFIX))
        return if (f.exists()) BitmapFactory.decodeFile(f.path) else null
    }

    fun add(context: Context, item: Item, icon: Bitmap?) {
        save(context, all(context).filter { it.key != item.key } + item)
        icon?.let { bmp -> runCatching { iconFile(context, item.key).outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) } } }
        // New shortcuts go straight onto Favorites so they appear on Home.
        if (!HomePrefs.isFavorite(context, PREFIX + item.key)) HomePrefs.toggleFavorite(context, PREFIX + item.key)
        AppCatalog.apps(context, reload = true)
    }

    fun remove(context: Context, pkg: String) {
        val key = pkg.removePrefix(PREFIX)
        save(context, all(context).filter { it.key != key })
        iconFile(context, key).delete()
        if (HomePrefs.isFavorite(context, pkg)) HomePrefs.toggleFavorite(context, pkg)
        AppCatalog.apps(context, reload = true)
    }

    /** Opens a shortcut; [options] can carry window bounds for PC mode. */
    fun launch(context: Context, pkg: String, options: Bundle? = null): Result<Unit> = runCatching {
        val item = find(context, pkg) ?: error("Shortcut not found")
        if (item.shortcutId != null) {
            context.getSystemService(LauncherApps::class.java)
                .startShortcut(item.owner, item.shortcutId, null, options, Process.myUserHandle())
        } else {
            val intent = Intent.parseUri(item.intentUri, Intent.URI_INTENT_SCHEME).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(intent, options)
        }
    }
}

/**
 * Receives "add to home screen" requests (Android 8+ pin API), used by GBox
 * and Chrome-style apps. Bob OS Home is the default launcher, so Android
 * routes these here.
 */
class AddShortcutActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val apps = getSystemService(LauncherApps::class.java)
        val request = runCatching { apps.getPinItemRequest(intent) }.getOrNull()
        val info = request?.shortcutInfo
        if (request != null && info != null && request.isValid) {
            val icon = runCatching {
                apps.getShortcutIconDrawable(info, resources.displayMetrics.densityDpi)?.toBitmap(192, 192)
            }.getOrNull()
            val label = (info.shortLabel ?: info.longLabel ?: "Shortcut").toString()
            val key = (info.`package` + "_" + info.id).replace(Regex("[^A-Za-z0-9_.-]"), "_")
            if (request.accept()) {
                Shortcuts.add(this, Shortcuts.Item(key, label, info.`package`, info.id, null), icon)
                Toast.makeText(this, "Added $label to Bob OS Home", Toast.LENGTH_SHORT).show()
            }
        }
        finish()
    }
}

/** Older apps add shortcuts with a broadcast instead of the pin API. */
class LegacyShortcutReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        @Suppress("DEPRECATION")
        val target = intent.getParcelableExtra<Intent>(Intent.EXTRA_SHORTCUT_INTENT) ?: return
        @Suppress("DEPRECATION")
        val label = intent.getStringExtra(Intent.EXTRA_SHORTCUT_NAME) ?: "Shortcut"
        @Suppress("DEPRECATION")
        val icon: Bitmap? = intent.getParcelableExtra(Intent.EXTRA_SHORTCUT_ICON)
            ?: runCatching {
                @Suppress("DEPRECATION")
                val res = intent.getParcelableExtra<Intent.ShortcutIconResource>(Intent.EXTRA_SHORTCUT_ICON_RESOURCE)!!
                val r = context.packageManager.getResourcesForApplication(res.packageName)
                @Suppress("DEPRECATION")
                r.getDrawable(r.getIdentifier(res.resourceName, null, null)).toBitmap(192, 192)
            }.getOrNull()
        val owner = target.component?.packageName ?: target.`package` ?: "unknown"
        val key = (owner + "_" + label).replace(Regex("[^A-Za-z0-9_.-]"), "_")
        Shortcuts.add(context, Shortcuts.Item(key, label, owner, null, target.toUri(Intent.URI_INTENT_SCHEME)), icon)
        Toast.makeText(context, "Added $label to Bob OS Home", Toast.LENGTH_SHORT).show()
    }
}
