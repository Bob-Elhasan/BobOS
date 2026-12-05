package com.bobos.shell.home

import android.content.Context
import com.bobos.shell.core.SafeJson
import com.bobos.shell.core.SafeJson.mapObjects
import org.json.JSONArray
import org.json.JSONObject

/**
 * Something on the desktop grid: an app icon (1×1) or a widget (w×h), on a page.
 * [key] is the app's package (or Bob OS shortcut key) for apps, the widget id for widgets.
 */
sealed class DesktopItem {
    abstract val page: Int
    abstract val col: Int
    abstract val row: Int
    abstract val w: Int
    abstract val h: Int
    abstract val key: String

    data class App(val pkg: String, override val page: Int, override val col: Int, override val row: Int) : DesktopItem() {
        override val w get() = 1
        override val h get() = 1
        override val key get() = "app:$pkg"
    }

    data class Widget(
        val id: Int,
        override val page: Int,
        override val col: Int,
        override val row: Int,
        override val w: Int,
        override val h: Int,
    ) : DesktopItem() {
        override val key get() = "widget:$id"
    }

    /** A folder of apps in one cell. [id] is stable; [apps] keeps your order. */
    data class Folder(
        val id: String,
        val name: String,
        val apps: List<String>,
        override val page: Int,
        override val col: Int,
        override val row: Int,
    ) : DesktopItem() {
        override val w get() = 1
        override val h get() = 1
        override val key get() = "folder:$id"
    }

    fun moved(page: Int, col: Int, row: Int): DesktopItem = when (this) {
        is App -> copy(page = page, col = col, row = row)
        is Widget -> copy(page = page, col = col, row = row)
        is Folder -> copy(page = page, col = col, row = row)
    }

    fun overlaps(o: DesktopItem) =
        page == o.page && col < o.col + o.w && col + w > o.col && row < o.row + o.h && row + h > o.row
}

/** What the home screen does for a gesture on empty desktop. */
enum class DesktopGesture(val label: String) {
    NONE("Nothing"),
    APP_DRAWER("All apps"),
    SEARCH("Search"),
    NOTIFICATIONS("Notifications"),
    CONTROLS("Controls"),
    LOCK("Lock screen"),
    ASSISTANT("Assistant"),
    EDIT("Edit desktop"),
}

/** How pages move when you swipe between them. */
enum class PageEffect(val label: String) {
    SLIDE("Slide"),
    CUBE("Cube"),
    STACK("Stack"),
    ZOOM("Zoom"),
    FADE("Fade"),
    TILT("Tilt"),
}

/** The desktop's look and behavior, all adjustable in Customize. */
data class DesktopLook(
    val columns: Int,
    val rows: Int,
    /** Icon size as a share of the cell (percent). */
    val iconPercent: Int,
    val labels: Boolean,
    val clock: String,
    val search: Boolean,
    val pageDots: Boolean,
    val showWorkspaces: Boolean,
    val locked: Boolean,
    val swipeUp: DesktopGesture,
    val swipeDown: DesktopGesture,
    val doubleTap: DesktopGesture,
    val pinch: DesktopGesture,
    val twoFingerUp: DesktopGesture,
    val twoFingerDown: DesktopGesture,
    val pageEffect: PageEffect,
    val wallpaperScroll: Boolean,
)

/**
 * The desktop's items and look, saved in the home preferences. On first use it
 * takes over the older layout: favorites become icons on page 1, widgets keep
 * their size and land in the first free space.
 */
object DesktopStore {
    private const val FILE = "bob_home"
    private const val ITEMS = "desktop_items"
    const val MAX_PAGES = 9

    private fun prefs(c: Context) = c.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    // ------------------------------------------------------------ look

    fun look(c: Context): DesktopLook {
        val p = prefs(c)
        fun gesture(key: String, default: DesktopGesture) =
            DesktopGesture.entries.firstOrNull { it.name == p.getString(key, null) } ?: default
        return DesktopLook(
            columns = p.getInt("grid_columns", 8),
            rows = p.getInt("grid_rows", 5),
            iconPercent = p.getInt("icon_percent", 60),
            labels = p.getBoolean("labels", true),
            clock = p.getString("clock", "large")!!,
            search = p.getBoolean("search_bar", true),
            pageDots = p.getBoolean("page_dots", true),
            showWorkspaces = p.getBoolean("show_workspaces", false),
            locked = p.getBoolean("desktop_locked", false),
            swipeUp = gesture("gesture_up", DesktopGesture.APP_DRAWER),
            swipeDown = gesture("gesture_down", DesktopGesture.NOTIFICATIONS),
            doubleTap = gesture("gesture_double", DesktopGesture.LOCK),
            pinch = gesture("gesture_pinch", DesktopGesture.EDIT),
            twoFingerUp = gesture("gesture_two_up", DesktopGesture.ASSISTANT),
            twoFingerDown = gesture("gesture_two_down", DesktopGesture.CONTROLS),
            pageEffect = PageEffect.entries.firstOrNull { it.name == p.getString("page_effect", null) } ?: PageEffect.SLIDE,
            wallpaperScroll = p.getBoolean("wallpaper_scroll", true),
        )
    }

    fun setLook(c: Context, l: DesktopLook) {
        prefs(c).edit()
            .putInt("grid_columns", l.columns)
            .putInt("grid_rows", l.rows)
            .putInt("icon_percent", l.iconPercent)
            .putBoolean("labels", l.labels)
            .putString("clock", l.clock)
            .putBoolean("search_bar", l.search)
            .putBoolean("page_dots", l.pageDots)
            .putBoolean("show_workspaces", l.showWorkspaces)
            .putBoolean("desktop_locked", l.locked)
            .putString("gesture_up", l.swipeUp.name)
            .putString("gesture_down", l.swipeDown.name)
            .putString("gesture_double", l.doubleTap.name)
            .putString("gesture_pinch", l.pinch.name)
            .putString("gesture_two_up", l.twoFingerUp.name)
            .putString("gesture_two_down", l.twoFingerDown.name)
            .putString("page_effect", l.pageEffect.name)
            .putBoolean("wallpaper_scroll", l.wallpaperScroll)
            .apply()
    }

    /** Back to the default look; icons, widgets and workspaces stay. */
    fun resetLook(c: Context) {
        prefs(c).edit().apply {
            listOf(
                "grid_columns", "grid_rows", "icon_percent", "labels", "clock", "search_bar", "page_dots",
                "show_workspaces", "desktop_locked", "gesture_up", "gesture_down", "gesture_double",
                "gesture_pinch", "gesture_two_up", "gesture_two_down", "page_effect", "wallpaper_scroll",
            ).forEach { remove(it) }
        }.apply()
    }

    // ------------------------------------------------------------ items

    fun load(c: Context): List<DesktopItem> {
        val p = prefs(c)
        if (!p.contains(ITEMS)) return migrate(c)
        return SafeJson.array(p, ITEMS).mapObjects { o ->
            when (o.optString("type")) {
                "widget" -> DesktopItem.Widget(o.getInt("id"), o.optInt("page"), o.getInt("col"), o.getInt("row"), o.getInt("w"), o.getInt("h"))
                "folder" -> {
                    val arr = o.optJSONArray("apps") ?: JSONArray()
                    DesktopItem.Folder(
                        o.getString("id"), o.optString("name", "Folder"), (0 until arr.length()).map { arr.getString(it) },
                        o.optInt("page"), o.getInt("col"), o.getInt("row"),
                    )
                }
                else -> DesktopItem.App(o.getString("pkg"), o.optInt("page"), o.getInt("col"), o.getInt("row"))
            }
        }
    }

    fun save(c: Context, items: List<DesktopItem>) {
        val arr = JSONArray()
        items.forEach { i ->
            val o = JSONObject().put("page", i.page).put("col", i.col).put("row", i.row)
            when (i) {
                is DesktopItem.App -> o.put("type", "app").put("pkg", i.pkg)
                is DesktopItem.Widget -> o.put("type", "widget").put("id", i.id).put("w", i.w).put("h", i.h)
                is DesktopItem.Folder -> o.put("type", "folder").put("id", i.id).put("name", i.name).put("apps", JSONArray(i.apps))
            }
            arr.put(o)
        }
        prefs(c).edit().putString(ITEMS, arr.toString()).apply()
    }

    /** The older home: favorites list and a separate widget board. */
    private fun migrate(c: Context): List<DesktopItem> {
        val look = look(c)
        val out = mutableListOf<DesktopItem>()
        WidgetStore.load(c).forEach { w ->
            val ww = w.w.coerceIn(1, look.columns)
            val hh = w.h.coerceIn(1, look.rows)
            val spot = firstFree(out, look, ww, hh) ?: return@forEach
            out += DesktopItem.Widget(w.id, spot.first, spot.second, spot.third, ww, hh)
        }
        prefs(c).getString("favorites", "")!!.split(",").filter { it.isNotBlank() }.forEach { pkg ->
            val spot = firstFree(out, look, 1, 1) ?: return@forEach
            out += DesktopItem.App(pkg, spot.first, spot.second, spot.third)
        }
        save(c, out)
        return out
    }

    /** First free (page, col, row) for a w×h item, page by page, row by row. Null when every page is full. */
    fun firstFree(items: List<DesktopItem>, look: DesktopLook, w: Int, h: Int, startPage: Int = 0): Triple<Int, Int, Int>? {
        for (page in (startPage until MAX_PAGES) + (0 until startPage)) {
            for (row in 0..(look.rows - h)) for (col in 0..(look.columns - w)) {
                val probe = DesktopItem.Widget(-1, page, col, row, w, h)
                if (items.none { it.overlaps(probe) }) return Triple(page, col, row)
            }
        }
        return null
    }

    /**
     * After the grid shrinks: anything that no longer fits moves to the first
     * free space (widgets shrink to the grid if they must). Nothing is dropped
     * while there is room on any page.
     */
    fun fitToGrid(c: Context) {
        val look = look(c)
        val items = load(c)
        val keep = items.filter { it.col + it.w <= look.columns && it.row + it.h <= look.rows }.toMutableList()
        if (keep.size == items.size) return
        items.filter { it !in keep }.forEach { i ->
            val w = i.w.coerceAtMost(look.columns)
            val h = i.h.coerceAtMost(look.rows)
            val spot = firstFree(keep, look, w, h, i.page) ?: return@forEach
            keep += when (i) {
                is DesktopItem.Widget -> i.copy(page = spot.first, col = spot.second, row = spot.third, w = w, h = h)
                else -> i.moved(spot.first, spot.second, spot.third)
            }
        }
        save(c, keep)
    }

    /** Pages in use (at least one). */
    fun pageCount(items: List<DesktopItem>) = ((items.maxOfOrNull { it.page } ?: 0) + 1).coerceIn(1, MAX_PAGES)

    // --------------------------------------------- apps (the old "favorites" API)

    fun hasApp(c: Context, pkg: String) = load(c).any { (it is DesktopItem.App && it.pkg == pkg) || (it is DesktopItem.Folder && pkg in it.apps) }

    /** Adds an app icon in the first free cell; false when the desktop is full. */
    fun addApp(c: Context, pkg: String, page: Int = 0): Boolean {
        val items = load(c)
        if (items.any { it is DesktopItem.App && it.pkg == pkg }) return true
        val spot = firstFree(items, look(c), 1, 1, page) ?: return false
        save(c, items + DesktopItem.App(pkg, spot.first, spot.second, spot.third))
        return true
    }

    fun removeApp(c: Context, pkg: String) = save(c, Folders.without(load(c).filterNot { it is DesktopItem.App && it.pkg == pkg }, pkg))
}

/** Folder rules: two icons make one, one app left turns it back into an icon, an empty one goes away. */
object Folders {
    fun newId() = java.util.UUID.randomUUID().toString().take(8)

    /** [dragged] dropped on [target]: a new folder in target's cell holding both. */
    fun make(items: List<DesktopItem>, dragged: DesktopItem.App, target: DesktopItem.App, name: String = "Folder"): List<DesktopItem> =
        items.filter { it.key != dragged.key && it.key != target.key } +
            DesktopItem.Folder(newId(), name, listOf(target.pkg, dragged.pkg), target.page, target.col, target.row)

    fun add(items: List<DesktopItem>, dragged: DesktopItem.App, folder: DesktopItem.Folder): List<DesktopItem> =
        items.filter { it.key != dragged.key }.map {
            if (it.key == folder.key) folder.copy(apps = (folder.apps - dragged.pkg) + dragged.pkg) else it
        }

    /** Folders after [pkg] leaves them, tidied. */
    fun without(items: List<DesktopItem>, pkg: String): List<DesktopItem> = tidy(
        items.map { if (it is DesktopItem.Folder && pkg in it.apps) it.copy(apps = it.apps - pkg) else it },
    )

    fun tidy(items: List<DesktopItem>): List<DesktopItem> = items.mapNotNull {
        if (it !is DesktopItem.Folder) it
        else when (it.apps.size) {
            0 -> null
            1 -> DesktopItem.App(it.apps[0], it.page, it.col, it.row)
            else -> it
        }
    }

    /** Takes [pkg] out of [folder] and puts it in the first free cell from that page. */
    fun takeOut(items: List<DesktopItem>, folder: DesktopItem.Folder, pkg: String, look: DesktopLook): List<DesktopItem> {
        val after = tidy(items.map { if (it.key == folder.key) folder.copy(apps = folder.apps - pkg) else it })
        val spot = DesktopStore.firstFree(after, look, 1, 1, folder.page) ?: return items
        return after + DesktopItem.App(pkg, spot.first, spot.second, spot.third)
    }

    /** Every app out on the desktop, folder gone. */
    fun ungroup(items: List<DesktopItem>, folder: DesktopItem.Folder, look: DesktopLook): List<DesktopItem> {
        val out = items.filter { it.key != folder.key }.toMutableList()
        folder.apps.forEachIndexed { i, pkg ->
            if (i == 0) {
                out += DesktopItem.App(pkg, folder.page, folder.col, folder.row)
            } else {
                val spot = DesktopStore.firstFree(out, look, 1, 1, folder.page) ?: return@forEachIndexed
                out += DesktopItem.App(pkg, spot.first, spot.second, spot.third)
            }
        }
        return out
    }
}
