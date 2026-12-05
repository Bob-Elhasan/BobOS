package com.bobos.shell

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Keeps one bad moment from taking the whole shell down, and writes down what
 * happened so it can be fixed.
 *
 * An error on the main thread normally kills Bob OS (and, after a few times,
 * Huawei shows "keeps closing"). Here the error is saved to a report and the
 * main thread carries on. If errors keep coming (several within seconds), Bob OS
 * stops the way Android normally would, so a broken state can't loop forever.
 * Reports stay on the tablet; Settings, About shows and copies them.
 */
object CrashGuard {
    private const val FILE = "problem_reports.txt"
    private const val MAX_BYTES = 48_000
    private const val BURST = 4
    private const val BURST_MS = 15_000L

    private val recent = ArrayDeque<Long>()
    private lateinit var file: File
    private var version = "?"

    fun install(context: Context) {
        file = File(context.filesDir, FILE)
        version = runCatching { context.packageManager.getPackageInfo(context.packageName, 0).versionName }.getOrNull() ?: "?"
        val system = Thread.getDefaultUncaughtExceptionHandler()
        // Background threads: write it down, then let Android handle it as usual.
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            record(thread.name, error)
            system?.uncaughtException(thread, error)
        }
        // Main thread: catch, write down, keep going.
        Handler(Looper.getMainLooper()).post {
            while (true) {
                try {
                    Looper.loop()
                } catch (error: Throwable) {
                    record("main", error)
                    if (error is OutOfMemoryError) onLowMemory()
                    if (tooMany()) throw error
                }
            }
        }
    }

    /** Frees what can be rebuilt (previews) after running low on memory. */
    var onLowMemory: () -> Unit = {}

    private fun tooMany(): Boolean {
        val now = SystemClock.uptimeMillis()
        recent.addLast(now)
        while (recent.isNotEmpty() && now - recent.first() > BURST_MS) recent.removeFirst()
        return recent.size >= BURST
    }

    @Synchronized
    private fun record(thread: String, error: Throwable) {
        Log.e("BobOS", "problem on $thread", error)
        runCatching {
            val stamp = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date())
            val entry = "=== $stamp  version $version  thread $thread\n${Log.getStackTraceString(error)}\n"
            val old = if (file.exists()) file.readText() else ""
            file.writeText((entry + old).take(MAX_BYTES))
        }
    }

    /** Newest first; empty when nothing went wrong. */
    fun reports(context: Context): String = File(context.filesDir, FILE).let { if (it.exists()) it.readText() else "" }

    fun clear(context: Context) {
        File(context.filesDir, FILE).delete()
    }
}
