package com.bobos.shell.shell

import android.content.pm.PackageManager
import android.graphics.Rect
import android.os.Handler
import android.os.Looper
import rikka.shizuku.Shizuku
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * Power features through Shizuku, which runs commands as the ADB shell user
 * (uid 2000) without root. Verified on Android 12: `am stack list` lists every
 * window with its bounds, `am task resize` moves and resizes any window.
 */
object Privileged {

    enum class State(val label: String) {
        NOT_INSTALLED("Off: start Bob Power with the command below"),
        NOT_RUNNING("Off: start Bob Power, or open Shizuku"),
        NO_PERMISSION("Shizuku is running: allow Bob OS in it"),
        READY("On"),
    }

    /** Which helper is doing the work right now. */
    fun backend(): String? = when {
        com.bobos.shell.power.BobPower.available -> "Bob Power"
        shizukuReady -> "Shizuku"
        else -> null
    }

    private val io = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())
    private const val REQUEST = 4242

    fun state(pm: PackageManager): State {
        if (com.bobos.shell.power.BobPower.available) return State.READY
        val installed = runCatching { pm.getPackageInfo("moe.shizuku.privileged.api", 0); true }.getOrDefault(false)
        if (!installed && !runCatching { Shizuku.pingBinder() }.getOrDefault(false)) return State.NOT_INSTALLED
        if (!runCatching { Shizuku.pingBinder() }.getOrDefault(false)) return State.NOT_RUNNING
        val granted = runCatching { Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED }.getOrDefault(false)
        return if (granted) State.READY else State.NO_PERMISSION
    }

    private val shizukuReady: Boolean
        get() = runCatching { Shizuku.pingBinder() && Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED }.getOrDefault(false)

    /** Bob Power (built in) first, Shizuku as a fallback. */
    val ready: Boolean
        get() = com.bobos.shell.power.BobPower.available || shizukuReady

    fun requestPermission() {
        runCatching { Shizuku.requestPermission(REQUEST) }
    }

    /** Runs a shell command as the shell user. Blocking: call off the main thread. */
    fun execBlocking(command: String, timeoutMs: Long = 4000): String? {
        if (com.bobos.shell.power.BobPower.available) {
            com.bobos.shell.power.BobPower.execBlocking(command)?.let { return it }
        }
        if (!shizukuReady) return null
        return runCatching {
            val m = Shizuku::class.java.getDeclaredMethod(
                "newProcess",
                Array<String>::class.java,
                Array<String>::class.java,
                String::class.java,
            )
            m.isAccessible = true
            val p = m.invoke(null, arrayOf("sh", "-c", command), null, null) as Process
            val out = p.inputStream.bufferedReader().readText()
            p.waitFor(timeoutMs, TimeUnit.MILLISECONDS)
            out
        }.onFailure { android.util.Log.w("BobOS", "shell failed: $command", it) }.getOrNull()
    }

    /** Runs a command in the background; [done] gets the output on the main thread. */
    fun exec(command: String, done: ((String?) -> Unit)? = null) {
        io.execute {
            val out = execBlocking(command)
            if (done != null) main.post { done(out) }
        }
    }
}

/** One open window (Android task), as `am stack list` reports it. */
data class TaskWindow(
    val taskId: Int,
    val rootTaskId: Int,
    val packageName: String,
    val bounds: Rect,
    val visible: Boolean,
    val freeform: Boolean,
)

/** Window control on top of [Privileged]. */
object Windows {

    private val rootRe = Regex("""RootTask id=(\d+) bounds=\[(-?\d+),(-?\d+)]\[(-?\d+),(-?\d+)]""")
    private val taskRe = Regex("""taskId=(\d+): ([\w.]+)/\S+ bounds=\[(-?\d+),(-?\d+)]\[(-?\d+),(-?\d+)] userId=\d+ visible=(true|false)""")

    fun parse(output: String): List<TaskWindow> {
        val result = ArrayList<TaskWindow>()
        var root = -1
        var freeform = false
        output.lineSequence().forEach { line ->
            rootRe.find(line)?.let {
                root = it.groupValues[1].toInt()
                freeform = false
                return@forEach
            }
            if (line.contains("mWindowingMode=freeform")) freeform = true
            taskRe.find(line)?.let { m ->
                val g = m.groupValues
                result += TaskWindow(
                    taskId = g[1].toInt(),
                    rootTaskId = root,
                    packageName = g[2],
                    bounds = Rect(g[3].toInt(), g[4].toInt(), g[5].toInt(), g[6].toInt()),
                    visible = g[7] == "true",
                    freeform = freeform,
                )
            }
        }
        return result
    }

    fun list(done: (List<TaskWindow>) -> Unit) = Privileged.exec("am stack list") { done(parse(it.orEmpty())) }

    fun resize(taskId: Int, r: Rect, done: (() -> Unit)? = null) =
        Privileged.exec("am task resize $taskId ${r.left} ${r.top} ${r.right} ${r.bottom}") { done?.invoke() }

    fun close(w: TaskWindow, done: (() -> Unit)? = null) =
        Privileged.exec("am stack remove ${w.rootTaskId}") { done?.invoke() }
}
