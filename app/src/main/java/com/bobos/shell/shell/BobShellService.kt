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
    var foregroundPkg: String? = null
        private set
    private var imeVisible = false
    private var foregroundKey: String? = null

    /** The app set as the home screen right now (Bob OS Home or Huawei's launcher). */
    private fun defaultHomePackage(): String? {
        // Asked on every window change, so the answer is kept for a few seconds.
        val now = android.os.SystemClock.uptimeMillis()
        if (now - homeCheckedAt < 5_000) return homePackage
        homeCheckedAt = now
        homePackage = runCatching {
            packageManager.resolveActivity(
                Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME),
                android.content.pm.PackageManager.MATCH_DEFAULT_ONLY,
            )?.activityInfo?.packageName
        }.getOrNull()
        return homePackage
    }

    private var homePackage: String? = null
    private var homeCheckedAt = -10_000L
    private var dock: DockOverlay? = null
    private var switcher: AppSwitcher? = null
    private var panels: Panels? = null
    private var launcher: Launcher? = null
    private var edges: EdgePulls? = null
    private var gestures: BottomGestures? = null
    private var flyout: SnapFlyout? = null
    private var strip: TaskbarStrip? = null
    private var homeSheetOpen = false
    private var stripActive = false

    /** What the screen shows right now: decides full dock vs bottom bar. */
    enum class ScreenMode { HOME, WINDOWED, FULL, SPLIT }

    private var screenMode = ScreenMode.HOME
    private var snap: SnapController? = null
    private val captureHandler = android.os.Handler(android.os.Looper.getMainLooper())
    private val mainHandler = android.os.Handler(android.os.Looper.getMainLooper())

    private val controlReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            when (intent.action) {
                ACTION_PAUSE -> setPaused(true)
                ACTION_RESUME -> setPaused(false)
                ACTION_SWITCHER -> toggleSwitcher()
                ACTION_POWER_TEST -> Privileged.exec("am stack list") { out ->
                    android.util.Log.i("BobOS", "power test via ${Privileged.backend()}: ${out?.lines()?.count { it.contains("taskId=") } ?: -1} windows; last error: ${com.bobos.shell.power.BobPower.lastError}")
                    applyStatusBar()
                }
                ACTION_FLYOUT -> flyout?.show(TaskWindow(0, 0, "com.android.settings", android.graphics.Rect(), true, true))
                ACTION_LAUNCHER -> toggleLauncher()
                ACTION_PANEL -> togglePanel(if (intent.getStringExtra("kind") == "controls") PanelKind.CONTROLS else PanelKind.NOTIFICATIONS)
            }
        }
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        running = true
        instance = this
        com.bobos.shell.power.BobPower.watch(this)
        com.bobos.shell.power.SelfStart.onPowerChanged(this, false)
        lastUiMode = resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK
        dock = DockOverlay(this, onSwitcher = { toggleSwitcher() })
        switcher = AppSwitcher(this)
        panels = Panels(this)
        launcher = Launcher(this)
        flyout = SnapFlyout(this).also { snap = SnapController(this, it) }
        strip = TaskbarStrip(
            this,
            onHome = { performGlobalAction(GLOBAL_ACTION_HOME) },
            onLauncher = { toggleLauncher() },
            onSwitcher = { toggleSwitcher() },
            onAssistant = { openAssistant() },
            onNotifications = { togglePanel(PanelKind.NOTIFICATIONS) },
            onControls = { togglePanel(PanelKind.CONTROLS) },
        )
        edges = EdgePulls(this) { kind -> togglePanel(kind) }
        gestures = BottomGestures(
            this,
            onDock = { if (DockPins.isDockEnabled(this)) dock?.revealFromGesture() },
            onHome = {
                panels?.hide()
                launcher?.hide()
            switcher?.hide()
                performGlobalAction(GLOBAL_ACTION_HOME)
            },
            onSwitcher = { if (switcher?.isShowing != true) toggleSwitcher() },
            onPreviousApp = { openPreviousApp() },
        )
        paused = getSharedPreferences(PREFS, MODE_PRIVATE).getBoolean(KEY_PAUSED, false)
        val debuggable = (applicationInfo.flags and android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE) != 0
        val filter = IntentFilter().apply {
            addAction(ACTION_PAUSE)
            addAction(ACTION_RESUME)
            addAction(ACTION_SWITCHER)
            addAction(ACTION_PANEL)
            addAction(ACTION_LAUNCHER)
            if (debuggable) {
                addAction(ACTION_FLYOUT)
                addAction(ACTION_POWER_TEST)
            }
        }
        // Only Bob OS itself may drive the shell. Test builds stay open so QA can script them over ADB.
        if (debuggable) registerReceiver(controlReceiver, filter)
        else registerReceiver(controlReceiver, filter, CONTROL_PERMISSION, null)
        // The helper can start (or stop) long after the shell: follow it.
        com.bobos.shell.power.BobPower.onChange = { up ->
            // Gone (Huawei killed it, or the cable was unplugged): try to bring it back by itself.
            com.bobos.shell.power.SelfStart.onPowerChanged(this, up)
            mainHandler.post {
                if (up) applyStatusBar()
                refreshStrip()
            }
        }
        if (!paused && DockPins.isDockEnabled(this)) dock?.show()
        syncEdges()
        postStatusNotification()
        // Shizuku may start after the shell: apply the status bar choice when it arrives.
        runCatching { rikka.shizuku.Shizuku.addBinderReceivedListenerSticky { applyStatusBar() } }
        InputLog.add("SHELL service connected (paused=$paused)")
    }

    override fun onUnbind(intent: Intent?): Boolean {
        // Switched off in Accessibility settings: hand the status bar back right away.
        ShellHealth.restoreStatusBar()
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        com.bobos.shell.power.BobPower.onChange = null
        mainHandler.removeCallbacksAndMessages(null)
        captureHandler.removeCallbacksAndMessages(null)
        runCatching { unregisterReceiver(controlReceiver) }
        dock?.hide()
        switcher?.hide()
        panels?.hide()
        launcher?.hide()
        edges?.hide()
        gestures?.hide()
        snap?.release()
        strip?.hide()
        // Give the status bar back when the shell stops.
        ShellHealth.restoreStatusBar()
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
        strip?.onDisplayChanged()
        syncEdges()
    }

    // ------------------------------------------------------------- pause

    fun setPaused(value: Boolean) {
        paused = value
        getSharedPreferences(PREFS, MODE_PRIVATE).edit().putBoolean(KEY_PAUSED, value).apply()
        if (value) {
            dock?.hide()
            switcher?.hide()
            panels?.hide()
            launcher?.hide()
            // Snap preview and layouts flyout too: paused means nothing of ours on screen.
            snap?.release()
            edges?.hide()
            gestures?.hide()
            strip?.hide()
            stripActive = false
            applyStatusBar()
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

    fun suppressDock(value: Boolean) {
        homeSheetOpen = value
        dock?.setSuppressed(homeSheetOpen || stripActive)
    }

    /**
     * Full screen or split: the dock collapses to the bottom bar.
     * Home or windows: the full dock.
     */
    private fun updateScreenMode(current: List<android.view.accessibility.AccessibilityWindowInfo>? = null) {
        val s = resources.displayMetrics
        val w = s.widthPixels
        val h = s.heightPixels
        val appRects = runCatching {
            (current ?: windows).filter { it.type == android.view.accessibility.AccessibilityWindowInfo.TYPE_APPLICATION }
                .map { android.graphics.Rect().also { r -> it.getBoundsInScreen(r) } }
        }.getOrDefault(emptyList())
        val onHome = foregroundKey?.endsWith("/true") == true
        val full = appRects.any { it.width() >= w * 0.97 && it.height() >= h * 0.85 }
        val halves = appRects.count {
            (it.width() in (w * 0.3).toInt()..(w * 0.72).toInt() && it.height() >= h * 0.8) ||
                (it.height() in (h * 0.3).toInt()..(h * 0.72).toInt() && it.width() >= w * 0.8)
        }
        val mode = when {
            halves >= 2 -> ScreenMode.SPLIT
            onHome && !full -> ScreenMode.HOME
            onHome -> if (appRects.size > 1) ScreenMode.WINDOWED else ScreenMode.HOME
            full -> ScreenMode.FULL
            appRects.isNotEmpty() -> ScreenMode.WINDOWED
            else -> ScreenMode.HOME
        }
        if (mode == screenMode && (strip?.isShowing == true) == stripActive) return
        screenMode = mode
        val wantStrip = !paused && DockPins.isDockEnabled(this) && (mode == ScreenMode.FULL || mode == ScreenMode.SPLIT)
        stripActive = wantStrip
        if (wantStrip) {
            strip?.show()
            refreshStrip()
        } else {
            strip?.hide()
        }
        dock?.setSuppressed(homeSheetOpen || stripActive)
    }

    /** Open apps for the bottom bar: real windows with Shizuku, recent apps otherwise. */
    private fun refreshStrip() {
        val st = strip ?: return
        if (!st.isShowing) return
        if (Privileged.ready) {
            Windows.list { tasks ->
                // Unknown (helper busy or gone): keep what the bar shows.
                if (tasks == null) return@list
                val open = tasks.filter { RecentApps.isLaunchable(this, it.packageName) }.distinctBy { it.packageName }
                    .mapNotNull { com.bobos.shell.home.AppCatalog.find(this, it.packageName) }
                st.update(open, foregroundPkg)
            }
        } else {
            st.update(RecentApps.forDock(this, emptySet(), limit = 8), foregroundPkg)
        }
    }

    /** Top-corner pull zones on or off, per settings. */
    /**
     * Empties the top status bar (clock, icons, notification icons) through
     * Shizuku when chosen; Bob OS's bottom bar shows that information instead.
     * Verified with `cmd statusbar send-disable-flag` on Android 12.
     */
    fun applyStatusBar() {
        if (!Privileged.ready) return
        val hide = !paused && ShellPrefs.hideStatusBar(this)
        Privileged.exec(
            if (hide) "cmd statusbar send-disable-flag clock system-icons notification-icons"
            else "cmd statusbar send-disable-flag none",
        )
    }

    fun syncEdges() {
        applyStatusBar()
        if (!paused && ShellPrefs.bobPanels(this)) edges?.show() else edges?.hide()
        if (!paused && ShellPrefs.bobGestures(this)) gestures?.refresh().also { gestures?.show() } else gestures?.hide()
    }

    /** Snap layouts for the front-most window (needs Shizuku). */
    fun showWindowMenu() {
        if (!Privileged.ready) {
            android.widget.Toast.makeText(this, "Snap layouts need Bob Power. Start it in Bob OS Settings, Windows.", android.widget.Toast.LENGTH_LONG).show()
            return
        }
        Windows.list { tasks -> tasks?.firstOrNull { it.visible && it.freeform }?.let { flyout?.show(it) } }
    }

    /** Swipe along the bottom edge: back to the app used before this one. */
    private fun openPreviousApp() {
        val prev = RecentApps.forDock(this, setOfNotNull(foregroundPkg), limit = 1).firstOrNull() ?: return
        com.bobos.shell.core.WindowLauncher.launchNormal(this, prev)
    }

    /** The app launcher, over whatever is on screen. On the home screen, home shows its own. */
    fun toggleLauncher() {
        switcher?.hide()
        panels?.hide()
        launcher?.toggle()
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
        panels?.hide()
        launcher?.hide()
        // The overview takes its own picture of the whole screen.
        sw.show()
    }

    /**
     * Overview keys, macOS and Windows style. Returns true when the key was used.
     * - Alt+Tab / Alt+Shift+Tab: cycle windows while Alt is held, release to open
     * - Recents key, Logo+Tab, Ctrl+Up: overview
     * - Ctrl+Logo+Left/Right: previous or next desktop
     */
    /** Keys of a chord Bob OS swallowed on the way down; their key-up is swallowed too. */
    private val chordKeys = HashSet<Int>()

    /** A Logo key went down and nothing else was pressed since: its release opens the launcher. */
    private var logoAlone = false

    /**
     * System-wide shortcuts, the PC way. Every Logo chord has a Ctrl+Alt twin,
     * because some keyboards keep the Logo key to themselves.
     *
     *   Logo (tap) or Alt+Space      launcher
     *   Logo/Ctrl+Alt + Left/Right   window left / right (again: third, two thirds)
     *   Logo/Ctrl+Alt + Up           maximize or restore
     *   Logo/Ctrl+Alt + Down         center
     *   Logo/Ctrl+Alt + Q            close window
     *   Logo + A / N                 control center / notifications
     *   Esc                          closes the launcher, panels and snap layouts
     */
    private fun shellChord(event: KeyEvent): Boolean {
        val code = event.keyCode
        val isLogo = code == KeyEvent.KEYCODE_META_LEFT || code == KeyEvent.KEYCODE_META_RIGHT
        if (event.action == KeyEvent.ACTION_UP) {
            if (isLogo && logoAlone) {
                logoAlone = false
                toggleLauncher()
                return false
            }
            return chordKeys.remove(code)
        }
        if (event.action != KeyEvent.ACTION_DOWN) return false
        if (isLogo) {
            logoAlone = event.repeatCount == 0 || logoAlone
            return false
        }
        logoAlone = false
        if (KeyEvent.isModifierKey(code)) return false

        val mod = event.isMetaPressed || (event.isCtrlPressed && event.isAltPressed)
        val left = com.bobos.shell.core.Snap.LEFT
        val right = com.bobos.shell.core.Snap.RIGHT
        val run: (() -> Unit)? = when {
            code == KeyEvent.KEYCODE_ESCAPE && (launcher?.showing == true || panels?.current != null || flyout?.showing == true) -> {
                { launcher?.hide(); panels?.hide(); flyout?.hide() }
            }
            code == KeyEvent.KEYCODE_SPACE && event.isAltPressed && !event.isCtrlPressed -> { { toggleLauncher() } }
            !mod -> null
            code == KeyEvent.KEYCODE_DPAD_LEFT && !(event.isCtrlPressed && event.isMetaPressed) -> { { WindowOps.snap(this, foregroundPkg, left) } }
            code == KeyEvent.KEYCODE_DPAD_RIGHT && !(event.isCtrlPressed && event.isMetaPressed) -> { { WindowOps.snap(this, foregroundPkg, right) } }
            code == KeyEvent.KEYCODE_DPAD_UP -> { { WindowOps.toggleMaximize(this, foregroundPkg) } }
            code == KeyEvent.KEYCODE_DPAD_DOWN -> { { WindowOps.center(this, foregroundPkg) } }
            code == KeyEvent.KEYCODE_Q -> { { WindowOps.close(this, foregroundPkg) } }
            code == KeyEvent.KEYCODE_A && event.isMetaPressed -> { { togglePanel(PanelKind.CONTROLS) } }
            code == KeyEvent.KEYCODE_N && event.isMetaPressed -> { { togglePanel(PanelKind.NOTIFICATIONS) } }
            else -> null
        }
        run ?: return false
        if (event.repeatCount == 0) runCatching { run() }.onFailure { InputLog.add("SHELL chord failed: ${it.message}") }
        chordKeys += code
        return true
    }

    private fun overviewKey(event: KeyEvent): Boolean {
        val sw = switcher ?: return false
        val code = event.keyCode
        val down = event.action == KeyEvent.ACTION_DOWN
        // Alt released while cycling: open the chosen window (let the key through too).
        if (!down && (code == KeyEvent.KEYCODE_ALT_LEFT || code == KeyEvent.KEYCODE_ALT_RIGHT) && sw.cycling) {
            sw.commit()
            return false
        }
        val combo = when {
            code == KeyEvent.KEYCODE_TAB && event.isAltPressed -> "alt-tab"
            code == KeyEvent.KEYCODE_APP_SWITCH -> "overview"
            code == KeyEvent.KEYCODE_TAB && event.isMetaPressed -> "overview"
            code == KeyEvent.KEYCODE_DPAD_UP && event.isCtrlPressed && !event.isAltPressed && !event.isShiftPressed -> "overview"
            code == KeyEvent.KEYCODE_DPAD_LEFT && event.isCtrlPressed && event.isMetaPressed -> "desk-prev"
            code == KeyEvent.KEYCODE_DPAD_RIGHT && event.isCtrlPressed && event.isMetaPressed -> "desk-next"
            code == KeyEvent.KEYCODE_ESCAPE && sw.cycling -> "cancel"
            else -> null
        } ?: return false
        if (!down) return consumed.remove(code)
        consumed += code
        if (event.repeatCount > 0 && combo != "alt-tab") return true
        when (combo) {
            "alt-tab" -> {
                val back = event.isShiftPressed
                if (sw.isShowing) sw.step(if (back) -1 else 1) else {
                    panels?.hide()
                    launcher?.hide()
                    sw.show(cycle = true, backwards = back)
                }
            }
            "overview" -> toggleSwitcher()
            "desk-prev" -> Desktops.switchTo(this, Desktops.current - 1)
            "desk-next" -> Desktops.switchTo(this, Desktops.current + 1)
            "cancel" -> sw.hide()
        }
        return true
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
        if (overviewKey(event)) return true
        if (shellChord(event)) return true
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
    /**
     * Opens the assistant. A picture of the screen is taken first (when screen
     * sharing is on), so the assistant sees the app, not itself.
     */
    fun openAssistant(prompt: String? = null) {
        if (com.bobos.shell.assistant.AssistantActivity.showing) {
            com.bobos.shell.assistant.AssistantActivity.dismiss()
            return
        }
        val open = { com.bobos.shell.assistant.AssistantActivity.open(this, prompt) }
        if (com.bobos.shell.assistant.AssistantStore.shareScreen(this) && foregroundPkg != packageName) {
            panels?.hide()
            launcher?.hide()
            com.bobos.shell.assistant.ScreenGrab.capture(this) { open() }
        } else {
            com.bobos.shell.assistant.ScreenGrab.clear()
            open()
        }
    }

    /** Runs a shell action from elsewhere in Bob OS (the assistant). Main thread. */
    fun perform(action: ShellAction) = run(action)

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
            ShellAction.ASSISTANT -> if (undo) com.bobos.shell.assistant.AssistantActivity.dismiss() else openAssistant()
            ShellAction.LAUNCHER -> toggleLauncher()
            ShellAction.WINDOW_MENU -> showWindowMenu()
            ShellAction.SNAP_LEFT -> WindowOps.snap(this, foregroundPkg, com.bobos.shell.core.Snap.LEFT)
            ShellAction.SNAP_RIGHT -> WindowOps.snap(this, foregroundPkg, com.bobos.shell.core.Snap.RIGHT)
            ShellAction.MAXIMIZE -> WindowOps.toggleMaximize(this, foregroundPkg)
            ShellAction.CENTER_WINDOW -> WindowOps.center(this, foregroundPkg)
            ShellAction.CLOSE_WINDOW -> WindowOps.close(this, foregroundPkg)
            ShellAction.NEXT_DESKTOP -> Desktops.switchTo(this, Desktops.current + 1)
            ShellAction.PREV_DESKTOP -> Desktops.switchTo(this, Desktops.current - 1)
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

    /** Huawei's recents screen, recognised by its window class or title. */
    private fun isHuaweiRecents(cls: String, event: AccessibilityEvent): Boolean {
        val text = (event.text.joinToString(" ") + " " + (event.contentDescription ?: "")).lowercase()
        return cls.contains("recent", ignoreCase = true) || cls.contains("Overview", ignoreCase = false) ||
            text.contains("recent apps") || text.contains("recents") || text.contains("multitask")
    }

    /** Is the thing this action opens currently open? */
    private fun isOpen(action: ShellAction): Boolean = when (action) {
        ShellAction.NOTIFICATIONS, ShellAction.QUICK_SETTINGS -> !ShellPrefs.bobPanels(this) && isShadeOpen()
        ShellAction.RECENTS -> lastAction == ShellAction.RECENTS && foregroundPkg == HOME_PACKAGE
        ShellAction.POWER_MENU -> lastAction == ShellAction.POWER_MENU && isSystemDialogOpen()
        ShellAction.OPEN_BOB_OS -> foregroundPkg == packageName
        ShellAction.ASSISTANT -> com.bobos.shell.assistant.AssistantActivity.showing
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
            // One read of the window list per event; everything below shares it.
            val now = runCatching { windows }.getOrDefault(emptyList())
            val ime = now.any { it.type == android.view.accessibility.AccessibilityWindowInfo.TYPE_INPUT_METHOD }
            if (ime != imeVisible) {
                imeVisible = ime
                dock?.setImeVisible(ime)
                // The bottom bar must never sit on top of the keyboard.
                strip?.setImeVisible(ime)
            }
            if (!paused) runCatching { snap?.onWindowsChanged(now) }
            if (!paused) updateScreenMode(now)
            return
        }
        if (event?.eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) return
        val pkg = event.packageName?.toString() ?: return
        // Ignore Bob OS's own overlays and the keyboard.
        if (pkg == "com.android.systemui") return
        val cls = event.className?.toString().orEmpty()
        if (pkg == HOME_PACKAGE && !paused) {
            InputLog.add("WINDOW $pkg/$cls ${event.text.joinToString(" ").take(60)}")
            if (ShellPrefs.replaceRecents(this) && isHuaweiRecents(cls, event)) {
                // Huawei's recents opened: step back out of it and show the Bob OS overview instead.
                performGlobalAction(GLOBAL_ACTION_BACK)
                android.os.Handler(mainLooper).postDelayed({ if (switcher?.isShowing != true) toggleSwitcher() }, 180)
                return
            }
        }
        val isHome = pkg == HOME_PACKAGE || pkg == defaultHomePackage() && (pkg != packageName || cls.endsWith("HomeActivity"))
        val isApp = isHome || pkg == packageName || RecentApps.isLaunchable(this, pkg)
        val key = "$pkg/$isHome"
        if (!isApp || key == foregroundKey) return
        foregroundKey = key
        foregroundPkg = pkg
        if (!isHome && pkg != packageName) Desktops.noteForeground(this, pkg)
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
        if (!paused) {
            updateScreenMode()
            refreshStrip()
        }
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
        const val ACTION_LAUNCHER = "com.bobos.shell.LAUNCHER"
        const val ACTION_FLYOUT = "com.bobos.shell.FLYOUT"
        const val ACTION_POWER_TEST = "com.bobos.shell.POWER_TEST"

        /** Signature permission: only apps signed like Bob OS can send shell commands. */
        const val CONTROL_PERMISSION = "com.bobos.shell.permission.CONTROL"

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
