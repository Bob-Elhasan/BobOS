package com.bobos.shell.power

import java.io.BufferedReader
import java.io.File
import java.io.InputStreamReader
import java.io.PrintWriter
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.security.SecureRandom
import java.util.Base64
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

/**
 * Bob Power: Bob OS's own privileged helper (a small, Bob-only take on what
 * Shizuku does). Started once per boot from ADB, so it runs as the shell
 * user (uid 2000) without root:
 *
 *   CP=$(pm path com.bobos.shell | head -1 | cut -d: -f2); CLASSPATH=$CP setsid app_process /system/bin --nice-name=bob_power com.bobos.shell.power.BobPowerServer >/dev/null 2>&1 </dev/null &
 *
 * It listens on 127.0.0.1 only, accepts a connection only with the secret key
 * it writes into Bob OS's own app folder (other apps can't read it), and runs
 * only the commands Bob OS needs.
 */
object BobPowerServer {
    const val PORT = 42420
    const val TOKEN_DIR = "/sdcard/Android/data/com.bobos.shell/files"
    const val TOKEN_FILE = "$TOKEN_DIR/power_token"

    /** Only these commands are ever run. */
    private val allowed = listOf(
        "am stack list",
        "am task resize ",
        "am stack remove ",
        "am start ",
        "cmd statusbar send-disable-flag",
        "settings put global enable_freeform_support ",
        "settings put global force_resizable_activities ",
        "dumpsys activity recents",
        "pm grant com.bobos.shell ",
        "id",
    )

    private fun isAllowed(cmd: String) =
        allowed.any { cmd == it.trim() || cmd.startsWith(it) } && cmd.none { it == ';' || it == '|' || it == '&' || it == '`' || it == '$' || it == '\n' }

    @JvmStatic
    fun main(args: Array<String>) {
        val server = try {
            ServerSocket(PORT, 8, InetAddress.getByName("127.0.0.1"))
        } catch (e: Exception) {
            println("Bob Power is already running.")
            return
        }
        val bytes = ByteArray(24).also { SecureRandom().nextBytes(it) }
        val token = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)
        val log = File("/data/local/tmp/bob_power.log")
        runCatching {
            File(TOKEN_DIR).mkdirs()
            File(TOKEN_FILE).writeText(token)
            log.writeText("started; key written to $TOKEN_FILE\n")
        }.onFailure { log.writeText("could not write key: ${it.message}\n") }
        println("Bob Power started.")
        while (true) {
            val socket = runCatching { server.accept() }.getOrNull() ?: continue
            thread(isDaemon = true) { handle(socket, token) }
        }
    }

    private fun handle(socket: Socket, token: String) = socket.use { s ->
        s.soTimeout = 15_000
        val input = BufferedReader(InputStreamReader(s.getInputStream()))
        val out = PrintWriter(s.getOutputStream(), true)
        if (input.readLine() != "TOKEN $token") {
            out.println("DENIED")
            return
        }
        val line = input.readLine() ?: return
        if (line == "PING") {
            out.println("PONG")
            return
        }
        val cmd = runCatching { String(Base64.getDecoder().decode(line.removePrefix("EXEC "))) }.getOrNull()
        if (cmd == null || !isAllowed(cmd.trim())) {
            out.println("DENIED")
            return
        }
        val result = runCatching {
            val p = ProcessBuilder("sh", "-c", cmd).redirectErrorStream(true).start()
            val text = p.inputStream.bufferedReader().readText()
            p.waitFor(10, TimeUnit.SECONDS)
            text
        }.getOrElse { "error: ${it.message}" }
        out.println("OK " + Base64.getEncoder().encodeToString(result.toByteArray()))
    }
}
