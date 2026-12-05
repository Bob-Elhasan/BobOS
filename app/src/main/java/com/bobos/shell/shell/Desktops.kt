package com.bobos.shell.shell

import android.accessibilityservice.AccessibilityService
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Rect
import android.os.Handler
import android.os.Looper
import com.bobos.shell.home.AppCatalog
import com.bobos.shell.core.WindowLauncher
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.Executors

/** One window remembered on a desktop: the app, and where it was. */
data class DesktopWindow(val pkg: String, val bounds: Rect? = null, val freeform: Boolean = false)

/** A desktop: its windows from back to front. */
data class Desktop(val id: Long, val windows: List<DesktopWindow>)

/**
 * Desktops (macOS Spaces / Windows virtual desktops) on top of Android.
 * Android has one pile of windows, so Bob OS keeps which app belongs to which
 * desktop. Switching goes Home (everything steps back), then brings the
 * target desktop's apps forward from back to front, and with Bob Power puts
 * each window back exactly where it was.
 */
object Desktops {
    private const val FILE = "bob_desktops"
    private val main = Handler(Looper.getMainLooper())
    private val io = Executors.newSingleThreadExecutor()

    private var loaded = false
    private val list = ArrayList<Desktop>()
    var current = 0
        private set

    /** True while a switch is bringing windows forward, so those launches aren't re-filed. */
    @Volatile
    var switching = false
        private set

    /** Last picture of each desktop, for the overview. Memory only. */
    private val thumbs = HashMap<Long, Bitmap>()

    @Synchronized
    fun all(c: Context): List<Desktop> {
        load(c)
        return list.toList()
    }

    fun count(c: Context) = all(c).size

    fun thumb(id: Long): Bitmap? = thumbs[id]
    fun setThumb(id: Long, b: Bitmap?) {
        if (b == null) thumbs.remove(id) else thumbs[id] = b
    }

    private fun load(c: Context) {
        if (loaded) return
        loaded = true
        val p = c.getSharedPreferences(FILE, Context.MODE_PRIVATE)
        val arr = runCatching { JSONArray(p.getString("desktops", "[]")) }.getOrDefault(JSONArray())
        for (i in 0 until arr.length()) {
            // Each desktop and window is read on its own: one bad entry is skipped, the rest stay.
            val o = arr.optJSONObject(i) ?: continue
            val ws = o.optJSONArray("windows") ?: JSONArray()
            val windows = (0 until ws.length()).mapNotNull { j ->
                runCatching {
                    val w = ws.getJSONObject(j)
                    val b = w.optJSONArray("b")?.let { Rect(it.getInt(0), it.getInt(1), it.getInt(2), it.getInt(3)) }
                    DesktopWindow(w.getString("pkg"), b, w.optBoolean("ff"))
                }.getOrNull()
            }
            list += Desktop(o.optLong("id", System.currentTimeMillis() + i), windows)
        }
        if (list.isEmpty()) list += Desktop(System.currentTimeMillis(), emptyList())
        current = p.getInt("current", 0).coerceIn(0, list.lastIndex)
    }

    private fun save(c: Context) {
        val arr = JSONArray()
        list.forEach { d ->
            val ws = JSONArray()
            d.windows.forEach { w ->
                val o = JSONObject().put("pkg", w.pkg).put("ff", w.freeform)
                w.bounds?.let { o.put("b", JSONArray(listOf(it.left, it.top, it.right, it.bottom))) }
                ws.put(o)
            }
            arr.put(JSONObject().put("id", d.id).put("windows", ws))
        }
        c.getSharedPreferences(FILE, Context.MODE_PRIVATE).edit().putString("desktops", arr.toString()).putInt("current", current).apply()
    }

    fun desktopOf(c: Context, pkg: String): Int = all(c).indexOfFirst { d -> d.windows.any { it.pkg == pkg } }

    fun packagesOn(c: Context, index: Int): List<String> = all(c).getOrNull(index)?.windows?.map { it.pkg }.orEmpty()

    /** An app came to the front: it now lives on the current desktop. */
    @Synchronized
    fun noteForeground(c: Context, pkg: String) {
        if (switching) return
        load(c)
        if (list[current].windows.lastOrNull()?.pkg == pkg) return
        val existing = list.flatMap { it.windows }.firstOrNull { it.pkg == pkg }
        for (i in list.indices) list[i] = list[i].copy(windows = list[i].windows.filter { it.pkg != pkg })
        list[current] = list[current].copy(windows = list[current].windows + (existing ?: DesktopWindow(pkg)))
        save(c)
    }

    /** An app was closed: forget it everywhere. */
    @Synchronized
    fun forget(c: Context, pkg: String) {
        load(c)
        for (i in list.indices) list[i] = list[i].copy(windows = list[i].windows.filter { it.pkg != pkg })
        save(c)
    }

    /**
     * Updates the current desktop from the real windows (Bob Power): visible
     * ones belong here, in their real order and position; closed apps go.
     */
    @Synchronized
    fun sync(c: Context, tasks: List<TaskWindow>) {
        if (switching) return
        syncLocked(c, tasks)
    }

    private fun syncLocked(c: Context, tasks: List<TaskWindow>) {
        load(c)
        val alive = tasks.map { it.packageName }.toSet()
        for (i in list.indices) list[i] = list[i].copy(windows = list[i].windows.filter { it.pkg in alive })
        // am stack list is front to back; desktops store back to front.
        val visible = tasks.filter { it.visible && RecentApps.isLaunchable(c, it.packageName) }.distinctBy { it.packageName }.reversed()
        val here = list[current].windows.associateBy { it.pkg }.toMutableMap()
        visible.forEach { t ->
            for (i in list.indices) if (i != current) list[i] = list[i].copy(windows = list[i].windows.filter { it.pkg != t.packageName })
            here.remove(t.packageName)
        }
        // Hidden windows already on this desktop stay at the back; visible ones on top in real order.
        list[current] = list[current].copy(
            windows = here.values.toList() + visible.map { DesktopWindow(it.packageName, Rect(it.bounds), it.freeform) },
        )
        save(c)
    }

    /** New empty desktop at the end. Returns its index. */
    @Synchronized
    fun add(c: Context): Int {
        load(c)
        list += Desktop(System.currentTimeMillis(), emptyList())
        save(c)
        return list.lastIndex
    }

    /** Removes a desktop; its windows move to the one before it (or the first). */
    @Synchronized
    fun remove(c: Context, index: Int) {
        load(c)
        if (list.size <= 1 || index !in list.indices) return
        val into = if (index == 0) 1 else index - 1
        list[into] = list[into].copy(windows = list[into].windows + list[index].windows)
        thumbs.remove(list[index].id)
        list.removeAt(index)
        if (current == index) current = if (into > index) into - 1 else into
        else if (current > index) current--
        save(c)
    }

    /** Moves an app to another desktop. */
    @Synchronized
    fun move(c: Context, pkg: String, to: Int) {
        load(c)
        if (to !in list.indices) return
        val w = list.flatMap { it.windows }.firstOrNull { it.pkg == pkg } ?: DesktopWindow(pkg)
        for (i in list.indices) list[i] = list[i].copy(windows = list[i].windows.filter { it.pkg != pkg })
        list[to] = list[to].copy(windows = list[to].windows + w)
        save(c)
    }

    /**
     * Shows desktop [target]: Home first, then each of its apps from back to
     * front, each put back where it was. [force] re-applies the current one
     * (after a window was moved away from it).
     */
    fun switchTo(service: AccessibilityService, target: Int, force: Boolean = false, onDone: (() -> Unit)? = null) {
        load(service)
        if (target !in list.indices || (target == current && !force) || switching) return
        switching = true
        io.execute {
            try {
                switchBlocking(service, target)
            } catch (t: Throwable) {
                android.util.Log.w("BobOS", "desktop switch failed", t)
            } finally {
                switching = false
                onDone?.let { main.post(it) }
            }
        }
    }

    private fun switchBlocking(service: AccessibilityService, target: Int) {
        run {
            // Remember exactly where things are on the desktop being left.
            // A failed read is "unknown": keep what is saved instead of wiping it.
            val tasks = if (Privileged.ready) Windows.listBlocking() else null
            val windows = synchronized(this) {
                if (tasks != null) syncLocked(service, tasks)
                current = target
                save(service)
                list[target].windows
            }
            main.post {
                service.performGlobalAction(AccessibilityService.GLOBAL_ACTION_HOME)
                DesktopHud.show(service, target, list.size)
            }
            Thread.sleep(350)
            windows.forEach { w ->
                val app = AppCatalog.find(service, w.pkg) ?: return@forEach
                main.post { WindowLauncher.launchNormal(service, app) }
                Thread.sleep(260)
                val b = w.bounds
                if (w.freeform && b != null && Privileged.ready) {
                    val task = Windows.listBlocking()?.firstOrNull { it.packageName == w.pkg }
                    task?.let { Privileged.execBlocking("am task resize ${it.taskId} ${b.left} ${b.top} ${b.right} ${b.bottom}") }
                }
            }
            Thread.sleep(400)
        }
    }
}
