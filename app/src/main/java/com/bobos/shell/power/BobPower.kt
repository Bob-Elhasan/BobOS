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

    /**
     * Starts Bob Power as the shell user. The one source of truth: the computer scripts in
     * tools/bob-power/ carry a copy (a unit test checks they match), and [SelfStart] runs it
     * through the tablet's own ADB.
     */
    const val START_COMMAND =
        "CP=\$(pm path com.bobos.shell | head -1 | cut -d: -f2); CLASSPATH=\$CP setsid app_process /system/bin " +
            "--nice-name=bob_power com.bobos.shell.power.BobPowerServer >/dev/null 2>&1 </dev/null &"

    /** Same command for a Mac or Linux terminal: `adb shell "<command>"`, with `$` kept for the tablet. */
    val PC_COMMAND = "adb shell \"" + START_COMMAND.replace("\"", "\\\"").replace("$", "\\$") + "\""

    /** Same command for a Windows Command Prompt, which leaves `$` alone. */
    val WINDOWS_COMMAND = "adb shell \"" + START_COMMAND + "\""

    @Volatile
    var available = false
        private set

    /** Told (on a background thread) each time the helper appears or goes away. */
    @Volatile
    var onChange: ((Boolean) -> Unit)? = null

    private fun setAvailable(value: Boolean) {
        if (available == value) return
        available = value
        runCatching { onChange?.invoke(value) }
    }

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
        poller.scheduleWithFixedDelay({ runCatching { setAvailable(ping()) } }, 0, 5, TimeUnit.SECONDS)
    }

    /** Check right now (blocking, background threads only). */
    fun refreshBlocking(): Boolean = ping().also { setAvailable(it) }

    private fun token(): String? = runCatching { tokenFile?.readText()?.trim() }.getOrNull()?.takeIf { it.isNotEmpty() }

    /** Why the last attempt failed, for diagnostics. */
    @Volatile
    var lastError: String? = null
        private set

    private fun talk(request: String, readTimeoutMs: Int = 3_000): String? {
        val key = token() ?: run {
            lastError = "no key file at ${tokenFile?.path} (exists=${tokenFile?.exists()})"
            return null
        }
        return runCatching {
            Socket().use { s ->
                s.connect(InetSocketAddress("127.0.0.1", BobPowerServer.PORT), 800)
                s.soTimeout = 2_000
                val out = PrintWriter(s.getOutputStream(), true)
                val input = BufferedReader(InputStreamReader(s.getInputStream()))
                val appNonce = PowerProtocol.nonce()
                out.println("HELLO $appNonce")
                val chal = input.readLine()?.split(' ')
                // Whoever holds the port must prove it has the key, or it is not our helper.
                if (chal == null || chal.size != 3 || chal[0] != "CHAL" ||
                    !PowerProtocol.same(chal[2], PowerProtocol.helperProof(key, appNonce))
                ) {
                    lastError = "the program on port ${BobPowerServer.PORT} is not Bob Power (restart Bob Power)"
                    return@use null
                }
                out.println("AUTH ${PowerProtocol.appProof(key, chal[1], appNonce)}")
                out.println(request)
                s.soTimeout = readTimeoutMs
                input.readLine().also { lastError = if (it == null) "no reply" else null }
            }
        }.onFailure { lastError = "${it.javaClass.simpleName}: ${it.message}" }.getOrNull()
    }

    private fun ping(): Boolean = talk("PING") == "PONG"

    /**
     * Runs an allowed command as the shell user. Blocking: background threads only.
     * Null when the helper is gone, refused the command, or it timed out.
     */
    fun execBlocking(command: String, timeoutMs: Long = 4000): String? {
        val encoded = Base64.getEncoder().encodeToString(command.toByteArray())
        val reply = talk("EXEC $encoded $timeoutMs", readTimeoutMs = (timeoutMs + 1500).toInt())
        if (reply == null) {
            // The helper stopped answering: say so now instead of at the next poll.
            setAvailable(false)
            return null
        }
        if (!reply.startsWith("OK")) {
            lastError = "helper answered $reply for: $command"
            return null
        }
        return runCatching { String(Base64.getDecoder().decode(reply.removePrefix("OK").trim())) }.getOrNull()
    }
}
