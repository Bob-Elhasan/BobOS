package com.bobos.shell.shell

import android.accessibilityservice.AccessibilityService
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.res.Configuration
import android.view.KeyEvent
import android.view.accessibility.AccessibilityEvent
import com.bobos.shell.InputLog
import com.bobos.shell.MainActivity
import com.bobos.shell.R

/**
 * Bob OS Shell service.
 *
 * Sees key events from every app before the app does, which is how Bob OS
 * catches M-Pencil Pro gestures and keyboard keys system-wide, and hosts the
 * shell's overlays.
 *
 * Safety rules (docs/COMPATIBILITY.md):
 * - Unbound keys always pass through untouched.
 * - Overlays never take focus and only take touches inside their own bounds.
 * - A notification lets the user pause the whole shell from anywhere.
 */
class BobShellService : AccessibilityService() {

    private val consumed = HashSet<Int>()
    private var dock: DockOverlay? = null
    private var glassPanel: GlassTestPanel? = null

    private val controlReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            when (intent.action) {
                ACTION_PAUSE -> setPaused(true)
                ACTION_RESUME -> setPaused(false)
            }
        }
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        running = true
        instance = this
        dock = DockOverlay(this)
        glassPanel = GlassTestPanel(this)
        paused = getSharedPreferences(PREFS, MODE_PRIVATE).getBoolean(KEY_PAUSED, false)
        registerReceiver(controlReceiver, IntentFilter().apply {
            addAction(ACTION_PAUSE)
            addAction(ACTION_RESUME)
        })
        if (!paused && DockPins.isDockEnabled(this)) dock?.show()
        postStatusNotification()
        InputLog.add("SHELL service connected (paused=$paused)")
    }

    override fun onDestroy() {
        runCatching { unregisterReceiver(controlReceiver) }
        dock?.hide()
        glassPanel?.hide()
        getSystemService(NotificationManager::class.java).cancel(NOTIFICATION_ID)
        instance = null
        running = false
        super.onDestroy()
    }

    /** Rotation and display changes: put overlays back where they belong. */
    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        dock?.onDisplayChanged()
        glassPanel?.hide()
    }

    // ------------------------------------------------------------- pause

    fun setPaused(value: Boolean) {
        paused = value
        getSharedPreferences(PREFS, MODE_PRIVATE).edit().putBoolean(KEY_PAUSED, value).apply()
        if (value) {
            dock?.hide()
            glassPanel?.hide()
        } else {
            syncDock()
        }
        postStatusNotification()
        InputLog.add("SHELL ${if (value) "paused" else "resumed"}")
    }

    private fun postStatusNotification() {
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL, "Bob OS Shell", NotificationManager.IMPORTANCE_MIN).apply {
                description = "Shows that the Bob OS shell is running, with a pause switch."
                setShowBadge(false)
            },
        )
        val toggle = PendingIntent.getBroadcast(
            this, 1,
            Intent(if (paused) ACTION_RESUME else ACTION_PAUSE).setPackage(packageName),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val open = PendingIntent.getActivity(
            this, 2,
            Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val n = Notification.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_bobos)
            .setContentTitle(if (paused) "Bob OS shell paused" else "Bob OS shell running")
            .setContentText(if (paused) "Dock, overlays and shortcuts are off." else "Tap Pause if anything misbehaves.")
            .setOngoing(true)
            .setContentIntent(open)
            .addAction(Notification.Action.Builder(null, if (paused) "Resume" else "Pause", toggle).build())
            .build()
        nm.notify(NOTIFICATION_ID, n)
    }

    // ------------------------------------------------------------- overlays

    /** Shows, hides or refreshes the test dock to match the saved settings. */
    fun syncDock() {
        val d = dock ?: return
        if (!paused && DockPins.isDockEnabled(this)) d.show() else d.hide()
    }

    fun showGlass(settings: GlassTestSettings) {
        if (!paused) glassPanel?.show(settings)
    }

    fun hideGlass() = glassPanel?.hide()

    // ------------------------------------------------------------------ keys

    override fun onKeyEvent(event: KeyEvent): Boolean {
        if (paused) return false
        val code = event.keyCode
        if (event.action == KeyEvent.ACTION_DOWN) {
            InputLog.add(
                "GLOBAL ${Bindings.describe(code)} (code=$code, scan=${event.scanCode}, meta=0x${Integer.toHexString(event.metaState)}, device=${event.device?.name})",
            )
        }
        val action = Bindings.get(this, code)
        if (action == ShellAction.NONE) return false

        when (event.action) {
            KeyEvent.ACTION_DOWN -> {
                if (event.repeatCount == 0) runCatching { run(action) }.onFailure { InputLog.add("SHELL action failed: ${it.message}") }
                consumed += code
                return true
            }
            KeyEvent.ACTION_UP -> return consumed.remove(code)
        }
        return false
    }

    private fun run(action: ShellAction) {
        InputLog.add("SHELL action: ${action.label}")
        when (action) {
            ShellAction.NONE -> Unit
            ShellAction.OPEN_BOB_OS -> startActivity(
                Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT),
            )
            ShellAction.TOGGLE_DOCK -> {
                DockPins.setDockEnabled(this, !DockPins.isDockEnabled(this))
                syncDock()
            }
            else -> action.globalAction?.let { performGlobalAction(it) }
        }
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) = Unit

    override fun onInterrupt() = Unit

    companion object {
        private const val CHANNEL = "bob_shell"
        private const val NOTIFICATION_ID = 42
        private const val PREFS = "bob_shell"
        private const val KEY_PAUSED = "paused"
        const val ACTION_PAUSE = "com.bobos.shell.PAUSE"
        const val ACTION_RESUME = "com.bobos.shell.RESUME"

        @Volatile
        var running: Boolean = false
            private set

        @Volatile
        var paused: Boolean = false
            private set

        @Volatile
        var instance: BobShellService? = null
            private set
    }
}
