package com.bobos.shell.power

import java.io.BufferedReader
import java.io.File
import java.io.InputStreamReader
import java.io.PrintWriter
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.Base64
import java.util.concurrent.Executors
import java.util.concurrent.Semaphore
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

/**
 * Bob Power: Bob OS's own privileged helper (a small, Bob-only take on what
 * Shizuku does). Started once per boot from ADB, so it runs as the shell
 * user (uid 2000) without root:
 *
 *   CP=$(pm path com.bobos.shell | head -1 | cut -d: -f2); CLASSPATH=$CP setsid app_process /system/bin --nice-name=bob_power com.bobos.shell.power.BobPowerServer >/dev/null 2>&1 </dev/null &
 *
 * It listens on 127.0.0.1 only, answers only a caller that proves it knows the
 * key written into Bob OS's own app folder (see [PowerProtocol]), and runs only
 * the exact commands Bob OS needs.
 */
object BobPowerServer {
    const val PORT = PowerProtocol.PORT
    const val TOKEN_DIR = "/sdcard/Android/data/com.bobos.shell/files"
    const val TOKEN_FILE = "$TOKEN_DIR/power_token"

    /** At most this many callers at once; more are turned away at the door. */
    private val slots = Semaphore(6)
    private val readers = Executors.newCachedThreadPool { r -> Thread(r).apply { isDaemon = true } }

    @JvmStatic
    fun main(args: Array<String>) {
        val server = try {
            ServerSocket(PORT, 8, InetAddress.getByName("127.0.0.1"))
        } catch (e: Exception) {
            println("Bob Power is already running.")
            return
        }
        val key = PowerProtocol.newKey()
        val log = File("/data/local/tmp/bob_power.log")
        runCatching {
            File(TOKEN_DIR).mkdirs()
            File(TOKEN_FILE).writeText(key)
            log.writeText("started; key written to $TOKEN_FILE\n")
        }.onFailure { log.writeText("could not write key: ${it.message}\n") }
        println("Bob Power started.")
        while (true) {
            val socket = runCatching { server.accept() }.getOrNull() ?: continue
            if (!slots.tryAcquire()) {
                runCatching { socket.close() }
                continue
            }
            thread(isDaemon = true) {
                try {
                    handle(socket, key)
                } catch (_: Throwable) {
                } finally {
                    slots.release()
                }
            }
        }
    }

    private fun handle(socket: Socket, key: String) = socket.use { s ->
        // A caller gets two seconds to prove itself, so strangers can't hold slots.
        s.soTimeout = 2_000
        val input = BufferedReader(InputStreamReader(s.getInputStream()))
        val out = PrintWriter(s.getOutputStream(), true)

        val hello = input.readLine()?.split(' ') ?: return
        if (hello.size != 2 || hello[0] != "HELLO" || hello[1].length !in 8..64) return
        val appNonce = hello[1]
        val helperNonce = PowerProtocol.nonce()
        out.println("CHAL $helperNonce ${PowerProtocol.helperProof(key, appNonce)}")

        val auth = input.readLine()?.split(' ') ?: return
        if (auth.size != 2 || auth[0] != "AUTH" || !PowerProtocol.same(auth[1], PowerProtocol.appProof(key, helperNonce, appNonce))) {
            out.println("DENIED")
            return
        }

        val request = input.readLine()?.split(' ') ?: return
        if (request.size == 1 && request[0] == "PING") {
            out.println("PONG")
            return
        }
        if (request.size != 3 || request[0] != "EXEC") {
            out.println("DENIED")
            return
        }
        val cmd = runCatching { String(Base64.getDecoder().decode(request[1])).trim() }.getOrNull()
        val timeoutMs = request[2].toLongOrNull()?.coerceIn(500, 15_000)
        if (cmd == null || timeoutMs == null || !PowerProtocol.isAllowed(cmd)) {
            out.println("DENIED")
            return
        }
        val result = run(cmd, timeoutMs)
        out.println(if (result == null) "TIMEOUT" else "OK " + Base64.getEncoder().encodeToString(result.toByteArray()))
    }

    /** Output of [cmd], or null if it did not finish in time (the process is then killed). */
    private fun run(cmd: String, timeoutMs: Long): String? {
        val p = runCatching { ProcessBuilder("sh", "-c", cmd).redirectErrorStream(true).start() }.getOrNull() ?: return null
        val reader = readers.submit<String> { p.inputStream.bufferedReader().use { it.readText() } }
        return try {
            reader.get(timeoutMs, TimeUnit.MILLISECONDS)
        } catch (_: Exception) {
            reader.cancel(true)
            runCatching { p.destroyForcibly() }
            null
        }
    }
}
