package com.bobos.shell.home

import com.bobos.shell.core.SafeJson
import com.bobos.shell.core.SafeJson.mapObjects
import android.content.Context
import android.os.Handler
import android.os.Looper
import com.bobos.shell.core.Snap
import com.bobos.shell.core.WindowLauncher
import org.json.JSONArray
import org.json.JSONObject

/** A saved set of apps that open together, each at its own snap position. */
data class Workspace(val name: String, val slots: List<Pair<String, Snap>>)

/** Ready-made layouts for new workspaces. */
enum class WorkspaceLayout(val label: String, val snaps: List<Snap>) {
    HALVES("Two halves", listOf(Snap.LEFT, Snap.RIGHT)),
    MAIN_SIDE("Main + side", listOf(Snap.LEFT_TWO_THIRDS, Snap.RIGHT_THIRD)),
    SIDE_MAIN("Side + main", listOf(Snap.LEFT_THIRD, Snap.RIGHT_TWO_THIRDS)),
    THREE("Left + two stacked", listOf(Snap.LEFT, Snap.TOP_RIGHT, Snap.BOTTOM_RIGHT)),
    QUAD("Four quarters", listOf(Snap.TOP_LEFT, Snap.TOP_RIGHT, Snap.BOTTOM_LEFT, Snap.BOTTOM_RIGHT)),
}

/** Home screen look, all user-adjustable from the Customize sheet. */
data class HomeLook(val clock: String, val columns: Int, val iconDp: Int, val showWorkspaces: Boolean)

object HomePrefs {
    fun look(context: Context): HomeLook {
        val p = context.getSharedPreferences(FILE, Context.MODE_PRIVATE)
        return HomeLook(
            clock = p.getString("clock", "large")!!,
            columns = p.getInt("columns", 4),
            iconDp = p.getInt("icon_dp", 68),
            showWorkspaces = p.getBoolean("show_workspaces", true),
        )
    }

    /** Back to default look; favorites, workspaces and widgets stay. */
    fun resetLook(context: Context) {
        context.getSharedPreferences(FILE, Context.MODE_PRIVATE).edit()
            .remove("clock").remove("columns").remove("icon_dp").remove("show_workspaces").apply()
    }

    fun setLook(context: Context, look: HomeLook) {
        context.getSharedPreferences(FILE, Context.MODE_PRIVATE).edit()
            .putString("clock", look.clock)
            .putInt("columns", look.columns)
            .putInt("icon_dp", look.iconDp)
            .putBoolean("show_workspaces", look.showWorkspaces)
            .apply()
    }

    private const val FILE = "bob_home"
    private const val FAVORITES = "favorites"
    private const val WORKSPACES = "workspaces"

    fun favorites(context: Context): List<String> =
        context.getSharedPreferences(FILE, Context.MODE_PRIVATE).getString(FAVORITES, "")!!
            .split(",").filter { it.isNotBlank() }

    fun isFavorite(context: Context, pkg: String) = pkg in favorites(context)

    fun toggleFavorite(context: Context, pkg: String) {
        val list = favorites(context).toMutableList()
        if (!list.remove(pkg)) list += pkg
        context.getSharedPreferences(FILE, Context.MODE_PRIVATE).edit().putString(FAVORITES, list.joinToString(",")).apply()
    }

    fun workspaces(context: Context): List<Workspace> =
        SafeJson.array(context.getSharedPreferences(FILE, Context.MODE_PRIVATE), WORKSPACES).mapObjects { o ->
            val slots = (o.optJSONArray("slots") ?: JSONArray()).mapObjects { s ->
                // A position this build doesn't know opens as a centered window instead of dropping the app.
                val snap = Snap.entries.firstOrNull { it.name == s.optString("snap") } ?: Snap.CENTER
                s.getString("pkg") to snap
            }
            Workspace(o.getString("name"), slots)
        }

    private fun saveAll(context: Context, list: List<Workspace>) {
        val arr = JSONArray()
        list.forEach { w ->
            arr.put(JSONObject().apply {
                put("name", w.name)
                put("slots", JSONArray().apply {
                    w.slots.forEach { (pkg, snap) -> put(JSONObject().put("pkg", pkg).put("snap", snap.name)) }
                })
            })
        }
        context.getSharedPreferences(FILE, Context.MODE_PRIVATE).edit().putString(WORKSPACES, arr.toString()).apply()
    }

    fun addWorkspace(context: Context, w: Workspace) = saveAll(context, workspaces(context).filter { it.name != w.name } + w)

    fun removeWorkspace(context: Context, name: String) = saveAll(context, workspaces(context).filter { it.name != name })

    /** Opens every app in the workspace at its position, one after another. */
    fun launch(context: Context, w: Workspace, onDone: (String) -> Unit) {
        val handler = Handler(Looper.getMainLooper())
        var failures = 0
        w.slots.forEachIndexed { i, (pkg, snap) ->
            handler.postDelayed({
                val app = AppCatalog.find(context, pkg)
                val r = if (app == null) Result.failure(IllegalStateException("not installed")) else WindowLauncher.launchSnapped(context, app, snap)
                if (r.isFailure) failures++
                if (i == w.slots.lastIndex) {
                    onDone(if (failures == 0) "Opened ${w.name}" else "Opened ${w.name}, $failures app(s) failed")
                }
            }, i * 450L)
        }
    }
}
