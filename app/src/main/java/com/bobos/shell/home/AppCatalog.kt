package com.bobos.shell.home

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.util.LruCache
import androidx.compose.runtime.mutableIntStateOf
import com.bobos.shell.core.AppEntry
import java.util.concurrent.Executors

/**
 * All launchable apps, with cached icons.
 *
 * The list is read from the system once, on a background thread, and again
 * only when an app is installed, updated or removed. Everything else in
 * Bob OS (home, dock, switcher, bar) reads this copy, so nothing asks the
 * package manager while the screen is drawing.
 */
object AppCatalog {

    private val icons = object : LruCache<String, Bitmap>(32 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap) = value.byteCount
    }

    /** Icons are drawn up to 80 dp; this covers that at the tablet's density without upscaling. */
    private const val ICON_PX = 240

    private val io = Executors.newSingleThreadExecutor { r -> Thread(r, "bob-apps").apply { isDaemon = true } }
    private val lock = Any()

    @Volatile
    private var cached: List<AppEntry>? = null

    @Volatile
    private var launchablePackages: Set<String> = emptySet()

    @Volatile
    private var started = false

    /** Goes up each time the list changes. Compose screens read it to refresh. */
    val version = mutableIntStateOf(0)

    /** Starts loading in the background and watches for installs and removals. Call once per process. */
    fun start(context: Context) {
        if (started) return
        started = true
        val app = context.applicationContext
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_PACKAGE_ADDED)
            addAction(Intent.ACTION_PACKAGE_REMOVED)
            addAction(Intent.ACTION_PACKAGE_CHANGED)
            addAction(Intent.ACTION_PACKAGE_REPLACED)
            addDataScheme("package")
        }
        app.registerReceiver(
            object : BroadcastReceiver() {
                override fun onReceive(c: Context, intent: Intent) {
                    intent.data?.schemeSpecificPart?.let { icons.remove(it) }
                    refresh(app)
                }
            },
            filter,
        )
        refresh(app)
    }

    /** Reloads in the background, then tells the screens. */
    fun refresh(context: Context) {
        val app = context.applicationContext
        io.execute {
            load(app)
            // Warm the icons too, so the first scroll through All apps is smooth.
            cached?.forEach { icon(app, it.packageName) }
        }
    }

    private fun load(context: Context): List<AppEntry> = synchronized(lock) {
        val pm = context.packageManager
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val list = runCatching {
            pm.queryIntentActivities(intent, PackageManager.MATCH_ALL)
                .filter { it.activityInfo.packageName != context.packageName || it.activityInfo.name.endsWith("MainActivity") }
                .map {
                    val pkg = it.activityInfo.packageName
                    // Your own name for the app, if you renamed it.
                    AppEntry(AppOverrides.label(context, pkg) ?: it.loadLabel(pm).toString(), pkg, it.activityInfo.name)
                }
                .distinctBy { it.packageName + "/" + it.activity }
        }.getOrElse { return@synchronized cached.orEmpty() }
        val all = list.plus(Shortcuts.asEntries(context)).sortedBy { it.label.lowercase() }
        launchablePackages = list.mapTo(HashSet()) { it.packageName }
        val changed = all != cached
        cached = all
        if (changed) android.os.Handler(android.os.Looper.getMainLooper()).post { version.intValue++ }
        all
    }

    /**
     * The app list. Instant once loaded. The very first call in a process may
     * load it on the spot, so [start] should run before any screen asks.
     */
    fun apps(context: Context, reload: Boolean = false): List<AppEntry> {
        if (!reload) cached?.let { return it }
        return load(context.applicationContext)
    }

    /** Can the user open this package from a launcher? No system call once loaded. */
    fun isLaunchable(context: Context, pkg: String): Boolean {
        if (cached == null) apps(context)
        return pkg in launchablePackages
    }

    fun find(context: Context, pkg: String): AppEntry? = apps(context).firstOrNull { it.packageName == pkg }

    /**
     * The app's icon as you set it up: your own pick for this app, else the
     * icon pack's, else the app's own, cut to the chosen shape.
     */
    fun icon(context: Context, pkg: String): Bitmap? {
        icons.get(pkg)?.let { return it }
        if (Shortcuts.isShortcut(pkg)) return Shortcuts.icon(context, pkg)?.also { icons.put(pkg, it) }
        return runCatching {
            val look = IconLookStore.get(context)
            val custom = AppOverrides.icon(context, pkg)?.split('/', limit = 2)?.takeIf { it.size == 2 }
                ?.let { (pack, name) -> IconPacks.drawable(context, pack, name) }
            val fromPack = if (custom == null && look.pack != null) {
                cached?.firstOrNull { it.packageName == pkg }?.let { e ->
                    IconPacks.forApp(context, look.pack, android.content.ComponentName(e.packageName, e.activity))
                }
            } else null
            val d = custom ?: fromPack ?: context.packageManager.getApplicationIcon(pkg)
            IconRenderer.render(d, ICON_PX, if (custom != null || fromPack != null) IconShape.SYSTEM else look.shape)
                .also { icons.put(pkg, it) }
        }.getOrNull()
    }

    /** Shape or icon pack changed: draw every icon again. */
    fun restyle(context: Context) {
        icons.evictAll()
        IconPacks.clear()
        refresh(context)
        android.os.Handler(android.os.Looper.getMainLooper()).post { version.intValue++ }
    }

    /** One app's icon changed. */
    fun forgetIcon(pkg: String) {
        icons.remove(pkg)
        android.os.Handler(android.os.Looper.getMainLooper()).post { version.intValue++ }
    }

    /** The icon if it is already in memory; never touches the system. For drawing code. */
    fun cachedIcon(pkg: String): Bitmap? = icons.get(pkg)

    /** Search: a word that starts with the query first, then anything containing it. */
    fun search(context: Context, query: String): List<AppEntry> = rank(apps(context), query)

    /** Pure ranking, kept separate so it can be unit tested. */
    fun rank(all: List<AppEntry>, query: String): List<AppEntry> {
        val q = query.trim().lowercase()
        if (q.isEmpty()) return all
        val starts = all.filter { app -> app.label.lowercase().split(' ', '-', '.').any { it.startsWith(q) } }
        val startSet = starts.toHashSet()
        val contains = all.filter { it !in startSet && (it.label.lowercase().contains(q) || it.packageName.contains(q)) }
        return starts + contains
    }
}
