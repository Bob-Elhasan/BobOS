package com.bobos.shell.power

import android.content.Context
import android.provider.Settings
import dadb.AdbAuthException
import dadb.AdbKeyPair
import dadb.Dadb
import java.io.File
import java.net.ConnectException
import java.net.InetSocketAddress
import java.net.Socket
import java.net.SocketTimeoutException
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Restarts Bob Power without a computer, until the tablet restarts.
 *
 * The computer script runs `adb tcpip 5555`, so the tablet's own ADB service keeps
 * listening on port 5555 until the next reboot. Bob OS then acts as its own ADB
 * client over 127.0.0.1:5555 (with the dadb library) and runs [BobPower.START_COMMAND].
 *
 * Consent: the first connection makes Android ask "Allow USB debugging?" for Bob OS's
 * own key. Nothing here gets around that prompt. Automatic restarts only happen after
 * the user has allowed the key once, so the prompt never pops up on its own.
 */
object SelfStart {
    const val ADB_PORT = 5555

    enum class Outcome {
        STARTED,
        ALREADY_RUNNING,
        /** Port 5555 is closed: the tablet restarted since the computer script ran. */
        NEEDS_COMPUTER,
        /** The tablet did not allow Bob OS's key (prompt declined or not answered). */
        NOT_ALLOWED,
        /** Connected, but Bob Power did not answer afterwards. */
        NO_ANSWER,
        BUSY,
    }

    class Result(val outcome: Outcome, val detail: String? = null) {
        val ok get() = outcome == Outcome.STARTED || outcome == Outcome.ALREADY_RUNNING

        /** Plain words for the user. */
        val message: String
            get() = when (outcome) {
                Outcome.STARTED -> "Bob Power is running."
                Outcome.ALREADY_RUNNING -> "Bob Power is already running."
                Outcome.NEEDS_COMPUTER -> "Needs your computer once after each restart."
                Outcome.NOT_ALLOWED -> "The tablet did not allow it. Tap Start Bob Power again, tick Always allow, then tap Allow."
                Outcome.NO_ANSWER -> "Bob Power did not start. Try again, or use your computer."
                Outcome.BUSY -> "Already starting. One moment."
            }
    }

    /** What the settings page shows, in plain words. */
    enum class Status(val label: String) {
        RUNNING("Running"),
        CAN_RESTART("Not running. It can restart itself: tap Start Bob Power."),
        NEEDS_COMPUTER("Not running. Needs your computer once after each restart."),
        NOT_SET_UP("Not running. Set it up with your computer once."),
    }

    private const val PREFS = "bob_power"
    private const val KEY_ALLOWED = "adb_key_allowed"
    private const val KEY_EVER_RAN = "ever_ran"
    private const val KEY_BOOT_PORT = "boot_port"
    private const val AUTO_GAP_MS = 60_000L

    private val busy = AtomicBoolean(false)
    private val auto = Executors.newSingleThreadScheduledExecutor { r -> Thread(r, "bob-selfstart").apply { isDaemon = true } }
    private val autoQueued = AtomicBoolean(false)
    @Volatile
    private var lastAuto = 0L

    private fun prefs(c: Context) = c.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /** True once the tablet has allowed Bob OS's ADB key (with "Always allow", it stays allowed). */
    fun keyAllowed(c: Context) = prefs(c).getBoolean(KEY_ALLOWED, false)

    /** Is the tablet's ADB listening on 127.0.0.1:5555? Blocking, quick. */
    fun portOpen(): Boolean = runCatching {
        Socket().use { it.connect(InetSocketAddress("127.0.0.1", ADB_PORT), 500) }
        true
    }.getOrDefault(false)

    /** Current state for the settings page. Blocking: background threads only. */
    fun statusBlocking(context: Context): Status {
        BobPower.watch(context)
        if (BobPower.refreshBlocking()) {
            prefs(context).edit().putBoolean(KEY_EVER_RAN, true).apply()
            return Status.RUNNING
        }
        return when {
            portOpen() -> Status.CAN_RESTART
            prefs(context).getBoolean(KEY_EVER_RAN, false) -> Status.NEEDS_COMPUTER
            else -> Status.NOT_SET_UP
        }
    }

    /**
     * Starts Bob Power over 127.0.0.1:5555 and waits up to ~5 s for it to answer.
     * Blocking: background threads only. [interactive] gives the user time to answer
     * the "Allow USB debugging?" prompt on the first connection.
     */
    fun tryStart(context: Context, interactive: Boolean = true): Result {
        if (!busy.compareAndSet(false, true)) return Result(Outcome.BUSY)
        try {
            BobPower.watch(context)
            if (BobPower.refreshBlocking()) return Result(Outcome.ALREADY_RUNNING)
            if (!portOpen()) return Result(Outcome.NEEDS_COMPUTER)
            val sent = runShell(context, BobPower.START_COMMAND, interactive)
            if (sent != null) return sent
            repeat(10) {
                Thread.sleep(500)
                if (BobPower.refreshBlocking()) {
                    prefs(context).edit().putBoolean(KEY_EVER_RAN, true).apply()
                    return Result(Outcome.STARTED)
                }
            }
            return Result(Outcome.NO_ANSWER, BobPower.lastError)
        } finally {
            busy.set(false)
        }
    }

    /**
     * Connects once so the tablet can allow Bob OS's key while Bob Power is already
     * running, so it can restart itself later. Blocking.
     */
    fun allowSelfRestart(context: Context): Result {
        if (!busy.compareAndSet(false, true)) return Result(Outcome.BUSY)
        try {
            if (!portOpen()) return Result(Outcome.NEEDS_COMPUTER)
            return runShell(context, "echo ok", interactive = true) ?: Result(Outcome.ALREADY_RUNNING)
        } finally {
            busy.set(false)
        }
    }

    /** Runs [command] through the tablet's own ADB. Null on success, otherwise why it failed. */
    private fun runShell(context: Context, command: String, interactive: Boolean): Result? {
        return try {
            // The first connection waits for the user to answer the prompt on screen.
            val readTimeout = if (interactive) 60_000 else 10_000
            Dadb.create("127.0.0.1", ADB_PORT, keyPair(context), connectTimeout = 1_500, socketTimeout = readTimeout).use { adb ->
                adb.shell(command)
            }
            prefs(context).edit().putBoolean(KEY_ALLOWED, true).apply()
            null
        } catch (t: Throwable) {
            android.util.Log.w("BobOS", "self start failed", t)
            Result(classify(t), "${t.javaClass.simpleName}: ${t.message}")
        }
    }

    /** Sorts a dadb failure into something the user can act on. */
    internal fun classify(t: Throwable): Outcome {
        val chain = generateSequence(t) { it.cause }.take(8).toList()
        return when {
            chain.any { it is ConnectException } -> Outcome.NEEDS_COMPUTER
            // Declined, or no answer in time: adbd hangs up or never replies.
            chain.any { it is AdbAuthException || it is SocketTimeoutException || it is java.io.EOFException } -> Outcome.NOT_ALLOWED
            else -> Outcome.NO_ANSWER
        }
    }

    /**
     * Called when Bob Power appears or goes away (and once when the shell starts).
     * When it is gone, tries to bring it back in the background, at most once a minute,
     * and only if the user already allowed Bob OS's key.
     */
    fun onPowerChanged(context: Context, up: Boolean) {
        val app = context.applicationContext
        if (up) {
            prefs(app).edit().putBoolean(KEY_EVER_RAN, true).apply()
            auto.execute { runCatching { keepPortAfterRestart(app) } }
            return
        }
        if (!keyAllowed(app) || !autoQueued.compareAndSet(false, true)) return
        val wait = (lastAuto + AUTO_GAP_MS - System.currentTimeMillis()).coerceAtLeast(0)
        auto.schedule({
            autoQueued.set(false)
            lastAuto = System.currentTimeMillis()
            runCatching {
                if (!BobPower.refreshBlocking() && portOpen()) {
                    val r = tryStart(app, interactive = false)
                    android.util.Log.i("BobOS", "Bob Power self start: ${r.outcome} ${r.detail ?: ""}")
                }
            }
        }, wait, TimeUnit.MILLISECONDS)
    }

    /**
     * Survives restarts: asks the tablet's ADB to listen on 5555 again after every boot
     * (`persist.adb.tcp.port`, which the shell user may set on many Android 12 builds).
     * Then [afterBoot] can start Bob Power with no computer. Huawei may refuse: the
     * answer is kept so the settings page can say which it is.
     */
    private fun keepPortAfterRestart(context: Context) {
        val out = BobPower.execBlocking(
            "setprop persist.adb.tcp.port $ADB_PORT 2>&1; getprop persist.adb.tcp.port", 4_000,
        ) ?: return
        val ok = out.trim().lines().lastOrNull()?.trim() == ADB_PORT.toString()
        prefs(context).edit().putString(KEY_BOOT_PORT, if (ok) "yes" else "no").apply()
        android.util.Log.i("BobOS", "keep ADB port after restart: $ok ($out)")
    }

    /** Null until Bob Power has run once; then whether it can start itself after a restart. */
    fun survivesRestart(c: Context): Boolean? = when (prefs(c).getString(KEY_BOOT_PORT, null)) {
        "yes" -> true
        "no" -> false
        else -> null
    }

    /**
     * Called when the shell starts (also right after the tablet boots). ADB comes up a little
     * after Bob OS, so this keeps trying for about two minutes, then gives up quietly.
     */
    fun afterBoot(context: Context) {
        val app = context.applicationContext
        if (!keyAllowed(app)) return
        auto.execute {
            if (survivesRestart(app) == true) {
                // Huawei can switch USB debugging off after an update; the port needs it on.
                runCatching {
                    val cr = app.contentResolver
                    if (Settings.Global.getInt(cr, Settings.Global.ADB_ENABLED, 0) != 1) {
                        Settings.Global.putInt(cr, Settings.Global.ADB_ENABLED, 1)
                    }
                }
            }
            repeat(24) {
                val done = runCatching {
                    if (BobPower.refreshBlocking()) return@runCatching true
                    if (!portOpen()) return@runCatching false
                    val r = tryStart(app, interactive = false)
                    android.util.Log.i("BobOS", "Bob Power after boot: ${r.outcome} ${r.detail ?: ""}")
                    r.ok
                }.getOrDefault(false)
                if (done) return@execute
                Thread.sleep(5_000)
            }
        }
    }

    /** Bob OS's own ADB key, kept in its private files folder. */
    private fun keyPair(context: Context): AdbKeyPair {
        val dir = File(context.filesDir, "adb").apply { mkdirs() }
        val priv = File(dir, "adbkey")
        val pub = File(dir, "adbkey.pub")
        if (!priv.exists() || !pub.exists()) {
            AdbKeyPair.generate(priv, pub)
            // The name shown next to the key in Android's list of allowed computers.
            runCatching { pub.writeText(pub.readText().replace(" unknown@unknown", " BobOS@tablet")) }
        }
        return AdbKeyPair.read(priv, pub)
    }
}
