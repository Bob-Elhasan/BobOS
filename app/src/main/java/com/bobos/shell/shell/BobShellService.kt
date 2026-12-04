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
    private var lastAction: ShellAction? = null
    private var foregroundPkg: String? = null
    private var imeVisible = false
    private var foregroundKey: String? = null

    /** The app set as the home screen right now (Bob OS Home or Huawei's launcher). */
    private fun defaultHomePackage(): String? = runCatching {
        packageManager.resolveActivity(
            Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME),
            android.content.pm.PackageManager.MATCH_DEFAULT_ONLY,
        )?.activityInfo?.packageName
    }.getOrNull()
    private var dock: DockOverlay? = null
    private var glassPanel: GlassTestPanel? = null
    private var switcher: AppSwitcher? = null
    private var panels: Panels? = null
    private var edges: EdgePulls? = null
    private var gestures: BottomGestures? = null
    private var flyout: SnapFlyout? = null
    private var snap: SnapController? = null
    private val captureHandler = android.os.Handler(android.os.Looper.getMainLooper())

    private val controlReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            when (intent.action) {
                ACTION_PAUSE -> setPaused(true)
                ACTION_RESUME -> setPaused(false)
                ACTION_SWITCHER -> toggleSwitcher()
                ACTION_FLYOUT -> flyout?.show(TaskWindow(0, 0, "com.android.settings", android.graphics.Rect(), true, true))
                ACTION_PANEL -> togglePanel(if (intent.getStringExtra("kind") == "controls") PanelKind.CONTROLS else PanelKind.NOTIFICATIONS)
            }
        }
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        running = true
        instance = this
        lastUiMode = resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK
        dock = DockOverlay(this, onSwitcher = { toggleSwitcher() })
        switcher = AppSwitcher(this)
        panels = Panels(this)
        flyout = SnapFlyout(this).also { snap = SnapController(this, it) }
        edges = EdgePulls(this) { kind -> togglePanel(kind) }
        gestures = BottomGestures(
            this,
            onDock = { if (DockPins.isDockEnabled(this)) dock?.revealFromGesture() },
            onHome = {
                panels?.hide()
                switcher?.hide()
                performGlobalAction(GLOBAL_ACTION_HOME)
            },
            onSwitcher = { if (switcher?.isShowing != true) toggleSwitcher() },
            onPreviousApp = { openPreviousApp() },
        )
        glassPanel = GlassTestPanel(this)
        paused = getSharedPreferences(PREFS, MODE_PRIVATE).getBoolean(KEY_PAUSED, false)
        registerReceiver(controlReceiver, IntentFilter().apply {
            addAction(ACTION_PAUSE)
            addAction(ACTION_RESUME)
            addAction(ACTION_SWITCHER)
            addAction(ACTION_PANEL)
            if ((applicationInfo.flags and android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE) != 0) addAction(ACTION_FLYOUT)
        })
        if (!paused && DockPins.isDockEnabled(this)) dock?.show()
        syncEdges()
        postStatusNotification()
        InputLog.add("SHELL service connected (paused=$paused)")
    }

    override fun onDestroy() {
        runCatching { unregisterReceiver(controlReceiver) }
        dock?.hide()
        glassPanel?.hide()
        switcher?.hide()
        panels?.hide()
        edges?.hide()
        gestures?.hide()
        snap?.release()
        getSystemService(NotificationManager::class.java).cancel(NOTIFICATION_ID)
        instance = null
        running = false
        super.onDestroy()
    }

    /** Rotation and display changes: put overlays back where they belong. */
    private var lastUiMode = -1

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        // Light/dark switch: rebuild the dock so it picks up the new Material colors.
        val ui = newConfig.uiMode and Configuration.UI_MODE_NIGHT_MASK
        if (lastUiMode != -1 && ui != lastUiMode) {
            dock?.hide()
            syncDock()
        }
        lastUiMode = ui
        dock?.onDisplayChanged()
        syncEdges()
        glassPanel?.hide()
    }

    // ------------------------------------------------------------- pause

    fun setPaused(value: Boolean) {
        paused = value
        getSharedPreferences(PREFS, MODE_PRIVATE).edit().putBoolean(KEY_PAUSED, value).apply()
        if (value) {
            dock?.hide()
            glassPanel?.hide()
            switcher?.hide()
            panels?.hide()
            edges?.hide()
            gestures?.hide()
        } else {
            syncDock()
            syncEdges()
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
            .setSmallIcon(R.drawable.ic_stat_bobos)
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

    fun suppressDock(value: Boolean) = dock?.setSuppressed(value)

    /** Top-corner pull zones on or off, per settings. */
    fun syncEdges() {
        if (!paused && ShellPrefs.bobPanels(this)) edges?.show() else edges?.hide()
        if (!paused && ShellPrefs.bobGestures(this)) gestures?.refresh().also { gestures?.show() } else gestures?.hide()
    }

    /** Snap layouts for the front-most window (needs Shizuku). */
    fun showWindowMenu() {
        if (!Privileged.ready) {
            android.widget.Toast.makeText(this, "Snap layouts need Shizuku. Set it up in Bob OS settings.", android.widget.Toast.LENGTH_LONG).show()
            return
        }
        Windows.list { tasks -> tasks.firstOrNull { it.visible && it.freeform }?.let { flyout?.show(it) } }
    }

    /** Swipe along the bottom edge: back to the app used before this one. */
    private fun openPreviousApp() {
        val prev = RecentApps.forDock(this, setOfNotNull(foregroundPkg), limit = 1).firstOrNull() ?: return
        com.bobos.shell.lab.WindowLauncher.launchNormal(this, prev)
    }

    fun togglePanel(kind: PanelKind) {
        if (paused) return
        switcher?.hide()
        panels?.toggle(kind)
    }

    /** Opens the switcher with a fresh preview of the app in front, or closes it. */
    fun toggleSwitcher() {
        val sw = switcher ?: return
        if (paused) return
        if (sw.isShowing) {
            sw.hide()
            return
        }
        val pkg = foregroundPkg
        if (pkg != null && pkg != HOME_PACKAGE && pkg != packageName) {
            Thumbnails.capture(this, pkg, stillValid = { foregroundPkg == pkg }) { sw.show() }
        } else {
            sw.show()
        }
    }

    // ------------------------------------------------------------------ keys

    override fun onKeyEvent(event: KeyEvent): Boolean {
        if (paused) return false
        val code = event.keyCode
        // Pen & Keys "learn" mode: the next key or pen gesture is captured, not acted on.
        learner?.let { learn ->
            if (event.action == KeyEvent.ACTION_DOWN && !KeyEvent.isModifierKey(code)) {
                learner = null
                consumed += code
                android.os.Handler(mainLooper).post { learn(code) }
            }
            return true
        }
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

    /**
     * Runs an action, or undoes it if it is already open, so the same pen
     * gesture or key opens and closes: notifications, quick settings, recents,
     * power menu, Bob OS and the dock all toggle.
     */
    private fun run(action: ShellAction) {
        val undo = isOpen(action)
        InputLog.add("SHELL action: ${action.label}${if (undo) " (close)" else ""}")
        when (action) {
            ShellAction.NONE -> Unit
            ShellAction.OPEN_BOB_OS -> if (undo) {
                performGlobalAction(GLOBAL_ACTION_BACK)
            } else {
                startActivity(
                    Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT),
                )
            }
            ShellAction.TOGGLE_DOCK -> {
                if (!DockPins.isDockEnabled(this)) {
                    DockPins.setDockEnabled(this, true)
                    syncDock()
                } else {
                    dock?.toggleVisible()
                }
            }
            ShellAction.APP_SWITCHER -> toggleSwitcher()
            ShellAction.WINDOW_MENU -> showWindowMenu()
            ShellAction.NOTIFICATIONS, ShellAction.QUICK_SETTINGS -> if (ShellPrefs.bobPanels(this)) {
                togglePanel(if (action == ShellAction.NOTIFICATIONS) PanelKind.NOTIFICATIONS else PanelKind.CONTROLS)
            } else performGlobalAction(
                if (undo) GLOBAL_ACTION_DISMISS_NOTIFICATION_SHADE else action.globalAction!!,
            )
            ShellAction.RECENTS, ShellAction.POWER_MENU -> performGlobalAction(
                if (undo) GLOBAL_ACTION_BACK else action.globalAction!!,
            )
            else -> action.globalAction?.let { performGlobalAction(it) }
        }
        lastAction = if (undo) null else action
    }

    /** Is the thing this action opens currently open? */
    private fun isOpen(action: ShellAction): Boolean = when (action) {
        ShellAction.NOTIFICATIONS, ShellAction.QUICK_SETTINGS -> !ShellPrefs.bobPanels(this) && isShadeOpen()
        ShellAction.RECENTS -> lastAction == ShellAction.RECENTS && foregroundPkg == HOME_PACKAGE
        ShellAction.POWER_MENU -> lastAction == ShellAction.POWER_MENU && isSystemDialogOpen()
        ShellAction.OPEN_BOB_OS -> foregroundPkg == packageName
        else -> false
    }

    private fun screenHeight() = resources.displayMetrics.heightPixels

    /** The pulled-down shade is a system window covering most of the screen. */
    private fun isShadeOpen(): Boolean = runCatching {
        windows.any { w ->
            val r = android.graphics.Rect()
            w.getBoundsInScreen(r)
            w.type == android.view.accessibility.AccessibilityWindowInfo.TYPE_SYSTEM && r.height() > screenHeight() / 2
        }
    }.getOrDefault(false)

    private fun isSystemDialogOpen(): Boolean = runCatching {
        windows.any { it.type == android.view.accessibility.AccessibilityWindowInfo.TYPE_SYSTEM && it.isActive }
    }.getOrDefault(false)

    // ----------------------------------------------------------- foreground

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event?.eventType == AccessibilityEvent.TYPE_WINDOWS_CHANGED) {
            // Keyboard shown or hidden: the dock must never cover it.
            val ime = runCatching { windows.any { it.type == android.view.accessibility.AccessibilityWindowInfo.TYPE_INPUT_METHOD } }.getOrDefault(false)
            if (ime != imeVisible) {
                imeVisible = ime
                dock?.setImeVisible(ime)
            }
            if (!paused) runCatching { snap?.onWindowsChanged(windows) }
            return
        }
        if (event?.eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) return
        val pkg = event.packageName?.toString() ?: return
        // Ignore Bob OS's own overlays and the keyboard.
        if (pkg == "com.android.systemui") return
        val cls = event.className?.toString().orEmpty()
        val isHome = pkg == HOME_PACKAGE || pkg == defaultHomePackage() && (pkg != packageName || cls.endsWith("HomeActivity"))
        val isApp = isHome || pkg == packageName || RecentApps.isLaunchable(this, pkg)
        val key = "$pkg/$isHome"
        if (!isApp || key == foregroundKey) return
        foregroundKey = key
        foregroundPkg = pkg
        RecentApps.record(this, pkg)
        // Preview for the switcher, once the app has drawn.
        if (!isHome && pkg != packageName && !paused) {
            captureHandler.removeCallbacksAndMessages(null)
            captureHandler.postDelayed({
                if (foregroundPkg == pkg && switcher?.isShowing != true) {
                    Thumbnails.capture(this, pkg, stillValid = { foregroundPkg == pkg && switcher?.isShowing != true })
                }
            }, 1200)
        }
        if (!paused) dock?.onForeground(pkg, isHome)
    }

    override fun onInterrupt() = Unit

    companion object {
        private const val CHANNEL = "bob_shell"
        private const val HOME_PACKAGE = "com.huawei.android.launcher"
        private const val NOTIFICATION_ID = 42
        private const val PREFS = "bob_shell"
        private const val KEY_PAUSED = "paused"
        const val ACTION_PAUSE = "com.bobos.shell.PAUSE"
        const val ACTION_RESUME = "com.bobos.shell.RESUME"
        const val ACTION_SWITCHER = "com.bobos.shell.SWITCHER"
        const val ACTION_PANEL = "com.bobos.shell.PANEL"
        const val ACTION_FLYOUT = "com.bobos.shell.FLYOUT"

        @Volatile
        var running: Boolean = false
            private set

        @Volatile
        var paused: Boolean = false
            private set

        @Volatile
        var instance: BobShellService? = null
            private set

        /** Set by Pen & Keys to capture the next key or pen gesture. */
        @Volatile
        var learner: ((Int) -> Unit)? = null
    }
}
