package com.bobos.shell.shell

import android.app.AppOpsManager
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.Intent
import android.os.Process
import com.bobos.shell.core.AppEntry

/**
 * Recently opened apps for the dock.
 *
 * Fed live by the shell service's window events (no extra permission), and
 * seeded from usage history when Usage access is granted.
 */
object RecentApps {
    private const val FILE = "bob_recents"
    private const val KEY = "packages"
    private const val MAX = 12

    /** Packages that are part of the system, not apps the user opened. */
    private val ignored = setOf(
        "com.android.systemui",
        "com.huawei.android.launcher",
        "android",
        "com.android.settings.intelligence",
        "com.huawei.systemmanager",
    )

    /** In-memory copy; the saved file is only read once per process. */
    private var memory: List<String>? = null

    @Synchronized
    private fun load(context: Context): MutableList<String> {
        val list = memory ?: context.getSharedPreferences(FILE, Context.MODE_PRIVATE).getString(KEY, "").orEmpty()
            .split(",").filter { it.isNotBlank() }.also { memory = it }
        return list.toMutableList()
    }

    @Synchronized
    private fun save(context: Context, list: List<String>) {
        val kept = list.take(MAX)
        memory = kept
        context.getSharedPreferences(FILE, Context.MODE_PRIVATE).edit().putString(KEY, kept.joinToString(",")).apply()
    }

    fun isLaunchable(context: Context, pkg: String): Boolean =
        pkg !in ignored && pkg != context.packageName && com.bobos.shell.home.AppCatalog.isLaunchable(context, pkg)

    /** Called when an app comes to the foreground. Returns true if the list changed. */
    fun record(context: Context, pkg: String): Boolean {
        if (!isLaunchable(context, pkg)) return false
        val list = load(context)
        if (list.firstOrNull() == pkg) return false
        list.remove(pkg)
        list.add(0, pkg)
        save(context, list)
        return true
    }

    fun forget(context: Context, pkg: String) {
        save(context, load(context).filter { it != pkg })
    }

    /** One-time seed from usage history, if Usage access is on. */
    fun seedFromUsage(context: Context) {
        if (load(context).isNotEmpty()) return
        val ops = context.getSystemService(AppOpsManager::class.java)
        val allowed = ops.unsafeCheckOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), context.packageName) ==
            AppOpsManager.MODE_ALLOWED
        if (!allowed) return
        val usm = context.getSystemService(UsageStatsManager::class.java)
        val end = System.currentTimeMillis()
        val events = usm.queryEvents(end - 3L * 24 * 60 * 60 * 1000, end)
        val order = ArrayList<String>()
        val e = UsageEvents.Event()
        while (events.hasNextEvent()) {
            events.getNextEvent(e)
            if (e.eventType == UsageEvents.Event.ACTIVITY_RESUMED) {
                order.remove(e.packageName)
                order.add(0, e.packageName)
            }
        }
        save(context, order.filter { isLaunchable(context, it) })
    }

    /** Packages, most recently used first. */
    fun order(context: Context): List<String> = load(context)

    /** Recent apps to show in the dock: newest first, not pinned. */
    fun forDock(context: Context, pinned: Set<String>, limit: Int = 6): List<AppEntry> =
        load(context).asSequence()
            .filter { it !in pinned }
            .mapNotNull { pkg -> com.bobos.shell.home.AppCatalog.find(context, pkg) }
            .take(limit)
            .toList()

    fun launchIntent(app: AppEntry): Intent = Intent(Intent.ACTION_MAIN)
        .addCategory(Intent.CATEGORY_LAUNCHER)
        .setClassName(app.packageName, app.activity)
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
}
