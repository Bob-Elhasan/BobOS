package com.bobos.shell.assistant

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Handler
import android.os.Looper
import com.bobos.shell.home.AppCatalog
import com.bobos.shell.core.AppEntry
import com.bobos.shell.core.Snap
import com.bobos.shell.core.WindowLauncher
import com.bobos.shell.shell.BobShellService
import com.bobos.shell.shell.Privileged
import com.bobos.shell.shell.ShellAction
import com.bobos.shell.shell.Windows
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/** One tool, described once and handed to both Claude and Gemini. */
data class ToolSpec(
    val name: String,
    val description: String,
    val properties: Map<String, Map<String, Any>> = emptyMap(),
    val required: List<String> = emptyList(),
)

/** What the assistants can do on the tablet, and the code that does it. */
object AssistantTools {

    private val positions = Snap.entries.map { it.name.lowercase() }

    val specs = listOf(
        ToolSpec(
            "open_app",
            "Open an installed app by its name. Optionally place it as a window: " +
                "full, center, left, right, left_third, right_third, left_two_thirds, right_two_thirds, top_left, top_right, bottom_left, bottom_right.",
            mapOf(
                "app" to mapOf("type" to "string", "description" to "App name as shown on the tablet, e.g. Brave, Notes, Settings"),
                "position" to mapOf("type" to "string", "enum" to positions, "description" to "Where to put the window. Omit for normal."),
            ),
            listOf("app"),
        ),
        ToolSpec("list_apps", "List the names of every installed app."),
        ToolSpec("list_open_windows", "List the open windows with their app and position on screen. Without Bob Power: the apps used most recently, newest first, without positions."),
        ToolSpec(
            "move_window",
            "Move an app's window to a position on screen (snap it). Without Bob Power the app is reopened in that place.",
            mapOf(
                "app" to mapOf("type" to "string", "description" to "App name or package of the open window"),
                "position" to mapOf("type" to "string", "enum" to positions),
            ),
            listOf("app", "position"),
        ),
        ToolSpec(
            "close_window",
            "Close an open app's window. Without Bob Power: leaves the app and stops it in the background; its Recents card stays.",
            mapOf("app" to mapOf("type" to "string", "description" to "App name or package of the open window")),
            listOf("app"),
        ),
        ToolSpec(
            "shell",
            "Open a part of Bob OS or run a system action.",
            mapOf(
                "action" to mapOf(
                    "type" to "string",
                    "enum" to listOf("home", "back", "notifications", "controls", "app_switcher", "screenshot", "lock", "toggle_dock"),
                ),
            ),
            listOf("action"),
        ),
        ToolSpec(
            "open_url",
            "Open a web page or link in the default browser.",
            mapOf("url" to mapOf("type" to "string", "description" to "Full https:// address")),
            listOf("url"),
        ),
    )

    private val main = Handler(Looper.getMainLooper())

    /**
     * Asks the user before something that loses work or locks the tablet.
     * Set by the assistant panel while it is on screen; blocks the calling
     * (background) thread until answered. With no panel to ask, the answer is no.
     */
    @Volatile
    var confirm: ((question: String) -> Boolean)? = null

    private fun allowed(question: String): Boolean = confirm?.invoke(question) ?: false

    private fun onMain(block: () -> String): String {
        if (Looper.myLooper() == Looper.getMainLooper()) return block()
        var out = "error: timed out"
        val latch = CountDownLatch(1)
        main.post {
            out = runCatching(block).getOrElse { "error: ${it.message}" }
            latch.countDown()
        }
        latch.await(5, TimeUnit.SECONDS)
        return out
    }

    private fun findApp(c: Context, name: String): AppEntry? {
        val apps = AppCatalog.apps(c)
        val n = name.trim().lowercase()
        return apps.firstOrNull { it.label.equals(n, true) || it.packageName.equals(n, true) }
            ?: apps.firstOrNull { it.label.lowercase().startsWith(n) }
            ?: AppCatalog.search(c, name).firstOrNull()
    }

    private fun snapOf(p: Any?): Snap? = (p as? String)?.let { s -> Snap.entries.firstOrNull { it.name.equals(s.trim(), true) } }

    private fun windowFor(c: Context, name: String) = run {
        val wins = Windows.listBlocking()?.filter { it.visible || it.freeform } ?: return@run null
        val pkg = findApp(c, name)?.packageName ?: name
        wins.firstOrNull { it.packageName == pkg } ?: wins.firstOrNull { it.packageName.contains(name.lowercase()) }
    }

    /** Runs a tool. Blocking: call from a background thread. Returns text for the model. */
    fun run(c: Context, name: String, args: Map<String, Any?>): String = runCatching {
        when (name) {
            "open_app" -> {
                val app = findApp(c, args["app"] as? String ?: return "error: app is required")
                    ?: return "error: no app called '${args["app"]}'. Call list_apps to see names."
                val snap = snapOf(args["position"])
                onMain {
                    val r = if (snap == null) WindowLauncher.launchNormal(c, app).map { "opened" } else WindowLauncher.launchSnapped(c, app, snap)
                    r.fold({ "${app.label}: $it" }, { "error opening ${app.label}: ${it.message}" })
                }
            }
            "list_apps" -> AppCatalog.apps(c).joinToString(", ") { it.label }
            "list_open_windows" -> {
                if (!Privileged.ready) {
                    val recent = com.bobos.shell.shell.RecentApps.forDock(c, emptySet(), limit = 10)
                    return if (recent.isEmpty()) "no recent apps (Usage access is off)" else
                        "recently used (Bob Power is off, so exact windows aren't known):\n" + recent.joinToString("\n") { "${it.label} (${it.packageName})" }
                }
                val wins = Windows.listBlocking() ?: return "error: the window list could not be read. Try again."
                if (wins.isEmpty()) "no open windows" else wins.joinToString("\n") {
                    val label = AppCatalog.apps(c).firstOrNull { a -> a.packageName == it.packageName }?.label ?: it.packageName
                    "$label (${it.packageName}) bounds=${it.bounds.toShortString()} ${if (it.freeform) "window" else "full screen"}${if (it.visible) "" else " hidden"}"
                }
            }
            "move_window" -> {
                val snap = snapOf(args["position"]) ?: return "error: unknown position"
                if (!Privileged.ready) {
                    val app = findApp(c, args["app"] as? String ?: return "error: app is required") ?: return "error: no app by that name"
                    return WindowLauncher.launchSnapped(c, app, snap).fold({ "reopened ${app.label} at ${snap.label.lowercase()}" }, { "error: ${it.message}" })
                }
                val w = windowFor(c, args["app"] as? String ?: return "error: app is required") ?: return "error: that app has no open window"
                val r = WindowLauncher.boundsFor(c, snap)
                Privileged.execBlocking("am task resize ${w.taskId} ${r.left} ${r.top} ${r.right} ${r.bottom}")
                "moved to ${snap.label.lowercase()}"
            }
            "close_window" -> {
                if (!Privileged.ready) {
                    val app = findApp(c, args["app"] as? String ?: return "error: app is required") ?: return "error: no app by that name"
                    if (!allowed("Close ${app.label}? Unsaved work in it may be lost.")) return "The user said no. Do not try again unless they ask."
                    android.os.Handler(android.os.Looper.getMainLooper()).post { com.bobos.shell.shell.WindowOps.softClose(c, app.packageName) }
                    return "closed (left the app and stopped it in the background)"
                }
                val w = windowFor(c, args["app"] as? String ?: return "error: app is required") ?: return "error: that app has no open window"
                val label = AppCatalog.apps(c).firstOrNull { it.packageName == w.packageName }?.label ?: w.packageName
                if (!allowed("Close $label? Unsaved work in it may be lost.")) return "The user said no. Do not try again unless they ask."
                Privileged.execBlocking("am stack remove ${w.rootTaskId}")
                "closed"
            }
            "shell" -> {
                val action = when (args["action"]) {
                    "home" -> ShellAction.HOME
                    "back" -> ShellAction.BACK
                    "notifications" -> ShellAction.NOTIFICATIONS
                    "controls" -> ShellAction.QUICK_SETTINGS
                    "app_switcher" -> ShellAction.APP_SWITCHER
                    "screenshot" -> ShellAction.SCREENSHOT
                    "lock" -> ShellAction.LOCK
                    "toggle_dock" -> ShellAction.TOGGLE_DOCK
                    else -> return "error: unknown action"
                }
                val shell = BobShellService.instance ?: return "error: the Bob OS shell is off"
                if (action == ShellAction.LOCK && !allowed("Lock the tablet?")) return "The user said no. Do not try again unless they ask."
                onMain { shell.perform(action); "done" }
            }
            "open_url" -> {
                val url = (args["url"] as? String)?.takeIf { it.startsWith("http://") || it.startsWith("https://") } ?: return "error: needs an http(s) address"
                onMain {
                    c.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                    "opened"
                }
            }
            else -> "error: unknown tool $name"
        }
    }.getOrElse { "error: ${it.message}" }

    fun systemPrompt(c: Context, allowControl: Boolean): String = buildString {
        append("You are the assistant built into Bob OS, a desktop-style shell running on a Huawei MatePad 11.5 S tablet ")
        append("(HarmonyOS 4.3 on Android 12, no Google services) with a magnetic keyboard and M-Pencil. ")
        append("The user is often working in several app windows side by side. ")
        append("Answer briefly and plainly; use short lists only when they help. ")
        if (allowControl) {
            append("You can operate the tablet with your tools: open apps, place windows, open panels and links. ")
            append("When the user asks you to do something on the tablet, do it with the tools instead of explaining how, then confirm in one short sentence. ")
            append("Bob Power is optional. Without it, moving a window reopens the app in place and closing leaves the app and stops it.")
        } else {
            append("Device control is turned off in settings, so explain steps instead of doing them.")
        }
        append(" If a screenshot is attached, it shows what was on screen when the user opened you.")
    }
}
