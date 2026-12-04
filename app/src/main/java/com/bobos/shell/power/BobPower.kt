package com.bobos.shell.power

import android.content.Context
import java.io.BufferedReader
import java.io.File
import java.io.InputStreamReader
import java.io.PrintWriter
import java.net.InetSocketAddress
import java.net.Socket
import java.util.Base64
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/** Bob OS's side of Bob Power: finds the running helper and sends it commands. */
object BobPower {

    /** The command to paste into an ADB app or `adb shell` after each restart. */
    const val START_COMMAND =
        "CP=\$(pm path com.bobos.shell | head -1 | cut -d: -f2); CLASSPATH=\$CP setsid app_process /system/bin " +
            "--nice-name=bob_power com.bobos.shell.power.BobPowerServer >/dev/null 2>&1 </dev/null &"

    /** Same command for a computer: `adb shell "<command>"`. */
    val PC_COMMAND = "adb shell \"" + START_COMMAND.replace("\"", "\\\"").replace("$", "\\$") + "\""

    @Volatile
    var available = false
        private set

    private var tokenFile: File? = null
    private val poller = Executors.newSingleThreadScheduledExecutor()
    private var started = false

    /** Starts checking for the helper every few seconds (off the main thread). */
    fun watch(context: Context) {
        // Creates Bob OS's app folder so the helper can leave its key there.
        val dir = context.getExternalFilesDir(null)
        tokenFile = File(dir ?: File(BobPowerServer.TOKEN_DIR), "power_token")
        if (started) return
        started = true
        poller.scheduleWithFixedDelay({ available = ping() }, 0, 5, TimeUnit.SECONDS)
    }

    /** Check right now (blocking, background threads only). */
    fun refreshBlocking(): Boolean = ping().also { available = it }

    private fun token(): String? = runCatching { tokenFile?.readText()?.trim() }.getOrNull()?.takeIf { it.isNotEmpty() }

    /** Why the last attempt failed, for diagnostics. */
    @Volatile
    var lastError: String? = null
        private set

    private fun talk(request: String): String? {
        val t = token() ?: run {
            lastError = "no key file at ${tokenFile?.path} (exists=${tokenFile?.exists()})"
            return null
        }
        return runCatching {
            Socket().use { s ->
                s.connect(InetSocketAddress("127.0.0.1", BobPowerServer.PORT), 800)
                s.soTimeout = 12_000
                val out = PrintWriter(s.getOutputStream(), true)
                val input = BufferedReader(InputStreamReader(s.getInputStream()))
                out.println("TOKEN $t")
                out.println(request)
                input.readLine().also { lastError = if (it == null) "no reply" else null }
            }
        }.onFailure { lastError = "${it.javaClass.simpleName}: ${it.message}" }.getOrNull()
    }

    private fun ping(): Boolean = talk("PING") == "PONG"

    /** Runs an allowed command as the shell user. Blocking: background threads only. */
    fun execBlocking(command: String): String? {
        val reply = talk("EXEC " + Base64.getEncoder().encodeToString(command.toByteArray())) ?: return null
        if (!reply.startsWith("OK ")) return null
        return String(Base64.getDecoder().decode(reply.removePrefix("OK ")))
    }
}
