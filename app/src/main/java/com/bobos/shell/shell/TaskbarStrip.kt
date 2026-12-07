package com.bobos.shell.shell

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.drawable.GradientDrawable
import android.os.BatteryManager
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.view.WindowManager
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import com.bobos.shell.R
import com.bobos.shell.core.AppEntry
import com.bobos.shell.core.Snap
import com.bobos.shell.core.WindowLauncher
import com.bobos.shell.home.AppCatalog
import com.bobos.shell.ui.Bob
import com.bobos.shell.ui.BobSurfaceDrawable
import com.bobos.shell.ui.BobTheme
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * The bottom bar, Bob OS's only dock. Home, apps, switcher and assistant on the
 * left; pinned apps, then other open apps, in the middle; notifications,
 * controls, clock and battery on the right, so the top status bar isn't needed.
 *
 * On Home it floats full size with rounded corners. Over an app it turns slim
 * and sits flush on the bottom edge (or hides, per settings) so it covers as
 * little of the app as possible. Hold an app on the bar for its menu: pin,
 * unpin, move, open in a window, close.
 */
class TaskbarStrip(
    private val context: Context,
    private val onHome: () -> Unit,
    private val onLauncher: () -> Unit,
    private val onSwitcher: () -> Unit,
    private val onAssistant: () -> Unit,
    private val onNotifications: () -> Unit,
    private val onControls: () -> Unit,
) {
    private val wm = context.getSystemService(WindowManager::class.java)
    private val density = context.resources.displayMetrics.density
    private val handler = Handler(Looper.getMainLooper())
    private var root: LinearLayout? = null
    private var appsRow: LinearLayout? = null
    private var clock: TextView? = null
    private var battery: TextView? = null
    private var badge: TextView? = null
    private var current: String? = null
    private var open: List<AppEntry> = emptyList()
    private var menu: View? = null

    /** Is the bar wanted at all (shell running, not paused, turned on)? */
    private var enabled = false
    private var onHomeScreen = true
    private var imeUp = false
    /** Hidden-over-apps mode: shown for a moment after a swipe up from the edge. */
    private var peeking = false
    /** The look the bar was built with, so a change rebuilds it. */
    private var builtSlim: Boolean? = null

    val isShowing get() = root != null

    companion object {
        /**
         * How much of the bottom of the screen the bar covers right now, as a
         * Compose state so Bob OS's own screens can keep their buttons clear of it.
         */
        val covered = androidx.compose.runtime.mutableStateOf(androidx.compose.ui.unit.Dp(0f))
    }

    private val tick = object : Runnable {
        override fun run() {
            updateStatus()
            // Wake just after the minute turns so the clock is never late, and
            // at least every 20 s for the battery and badge.
            val toMinute = 60_000 - System.currentTimeMillis() % 60_000 + 50
            handler.postDelayed(this, minOf(20_000L, toMinute))
        }
    }

    private val endPeek = Runnable {
        peeking = false
        apply()
    }

    private fun dp(v: Float) = (v * density).toInt()

    private val touchPx get() = dp(Bob.Size.touch.value)

    /** Gap between the floating bar and the screen edges (full bar only). */
    private val marginPx get() = dp(Bob.Space.sm.value)

    // ------------------------------------------------------------ state in

    /** Bar on or off as a whole (shell paused, or turned off in settings). */
    fun setEnabled(value: Boolean) {
        enabled = value
        apply()
    }

    /** Home (or Bob OS's own screens) in front: full bar. An app: slim, full or hidden. */
    fun setOnHome(value: Boolean) {
        if (value == onHomeScreen) return
        onHomeScreen = value
        if (value) peeking = false
        apply()
    }

    /** The on-screen keyboard owns the bottom of the screen while it is up. */
    fun setImeVisible(value: Boolean) {
        imeUp = value
        syncEdge()
        root?.visibility = if (value) View.GONE else View.VISIBLE
        if (value) closeMenu()
        updateCovered()
    }

    /** Swipe up from the bottom edge while the bar is hidden over an app: show it for a while. */
    fun peek() {
        if (!enabled) return
        peeking = true
        apply()
        handler.removeCallbacks(endPeek)
        handler.postDelayed(endPeek, PEEK_MS)
    }

    /** New list of open apps and which one is in front. */
    fun update(openApps: List<AppEntry>, front: String?) {
        open = openApps
        current = front
        populate()
    }

    /** Pins or settings changed: redraw. */
    fun refresh() {
        rebuild()
    }

    fun onDisplayChanged() = rebuild()

    fun hide() {
        enabled = false
        remove()
        syncEdge()
    }

    // ------------------------------------------------------------ auto-hide edge

    private var edge: View? = null

    /**
     * While the bar is auto-hidden over an app and Bob OS's own bottom gestures
     * are off, a thin invisible strip on the bottom edge still lets a swipe up
     * bring the bar back. Taps on it go through to the app.
     */
    private fun syncEdge() {
        val want = enabled && !onHomeScreen && !peeking && !imeUp &&
            DockPins.inApps(context) == BarInApps.HIDDEN && !ShellPrefs.bobGestures(context)
        if (want == (edge != null)) return
        if (!want) {
            edge?.let { runCatching { wm.removeView(it) } }
            edge = null
            return
        }
        val v = View(context)
        var sx = 0f
        var sy = 0f
        var at = 0L
        var fired = false
        v.setOnTouchListener { _, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> { sx = e.rawX; sy = e.rawY; at = e.eventTime; fired = false }
                MotionEvent.ACTION_MOVE -> if (!fired && sy - e.rawY > 12 * density) { fired = true; peek() }
                MotionEvent.ACTION_UP -> if (!fired && TapThrough.isTap(e.rawX - sx, e.rawY - sy, e.eventTime - at, density)) {
                    (context as? android.accessibilityservice.AccessibilityService)?.let { TapThrough.pass(it, v, e.rawX, e.rawY) }
                }
            }
            true
        }
        val lp = WindowManager.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            dp(28f),
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            android.graphics.PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.BOTTOM
            y = SystemEdge.bottom(wm, density)
        }
        if (runCatching { wm.addView(v, lp) }.isSuccess) edge = v
    }

    // ------------------------------------------------------------ layout

    private fun wantShown() = enabled && (onHomeScreen || peeking || DockPins.inApps(context) != BarInApps.HIDDEN)

    private fun wantSlim() = !onHomeScreen && DockPins.inApps(context) == BarInApps.COMPACT

    private fun apply() {
        syncEdge()
        if (!wantShown()) {
            remove()
            return
        }
        if (root != null && builtSlim == wantSlim()) return
        rebuild()
    }

    private fun rebuild() {
        remove()
        if (wantShown()) build(wantSlim())
    }

    private fun remove() {
        handler.removeCallbacks(tick)
        closeMenu()
        root?.let { runCatching { wm.removeView(it) } }
        root = null
        builtSlim = null
        updateCovered()
    }

    private fun barHeightPx(slim: Boolean) = dp((if (slim) Bob.Size.barCompact else Bob.Size.bar).value)

    private fun build(slim: Boolean) {
        val pal = BobTheme.palette(context)
        val bar = object : LinearLayout(context) {
            // Any touch on the bar keeps a peek going.
            override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
                if (peeking) {
                    handler.removeCallbacks(endPeek)
                    if (ev.actionMasked == MotionEvent.ACTION_UP) handler.postDelayed(endPeek, PEEK_MS)
                }
                return super.dispatchTouchEvent(ev)
            }
        }.apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(Bob.Space.md.value), 0, dp(Bob.Space.lg.value), 0)
            // Full: floats just off the edges with soft corners. Slim: flush, like a taskbar.
            background = BobSurfaceDrawable.floating(context, if (slim) 0f else Bob.Radius.LG)
        }
        val h = barHeightPx(slim)
        bar.addView(iconButton(R.drawable.ic_dock_home, "Home", h) { onHome() })
        bar.addView(iconButton(R.drawable.ic_dock_apps, "Apps", h) { onLauncher() })
        bar.addView(iconButton(R.drawable.ic_dock_switcher, "App switcher", h) { onSwitcher() })
        bar.addView(iconButton(R.drawable.ic_bar_assistant, "Assistant", h) { onAssistant() })
        // Apps sit in the middle of the bar, like a desktop taskbar, not jammed against the buttons.
        val row = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
        }
        appsRow = row
        bar.addView(HorizontalScrollView(context).apply {
            isHorizontalScrollBarEnabled = false
            isFillViewport = true
            addView(row, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f)
        })

        // Right side: notifications (with count), controls, clock, battery.
        val bell = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(iconButton(R.drawable.ic_bar_notifications, "Notifications", h) { onNotifications() })
            badge = TextView(context).apply {
            typeface = com.bobos.shell.ui.Bob.typeface(context)
                textSize = Bob.Type.LABEL
                setTextColor(pal.onPrimary)
                background = GradientDrawable().apply { cornerRadius = Bob.Radius.SM * density; setColor(pal.primary) }
                setPadding(dp(Bob.Space.xs.value), 0, dp(Bob.Space.xs.value), 0)
                visibility = View.GONE
            }
            addView(badge)
        }
        bar.addView(bell)
        bar.addView(iconButton(R.drawable.ic_bar_controls, "Controls", h) { onControls() })
        clock = statusText(pal.onSurface, if (slim) Bob.Type.BODY else Bob.Type.BODY_LARGE).also { bar.addView(it) }
        battery = statusText(pal.onSurfaceVariant, if (slim) Bob.Type.BODY_SMALL else Bob.Type.BODY).also { bar.addView(it) }

        val width = wm.currentWindowMetrics.bounds.width()
        val lp = WindowManager.LayoutParams(
            if (slim) width else width - 2 * marginPx,
            h,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
            y = restingY() + if (slim) 0 else marginPx
        }
        // Only count the bar as shown if the system accepted it.
        if (runCatching { wm.addView(bar, lp) }.isFailure) return
        root = bar
        builtSlim = slim
        bar.visibility = if (imeUp) View.GONE else View.VISIBLE
        updateCovered()
        populate()
        handler.post(tick)
    }

    private fun updateCovered() {
        val slim = builtSlim
        covered.value = when {
            root == null || imeUp || slim == null -> androidx.compose.ui.unit.Dp(0f)
            slim -> Bob.Size.barCompact
            else -> Bob.Size.bar + Bob.Space.sm
        }
    }

    private fun restingY(): Int =
        wm.currentWindowMetrics.windowInsets.getInsets(WindowInsets.Type.systemGestures() or WindowInsets.Type.navigationBars()).bottom

    // ------------------------------------------------------------ apps

    private fun populate() {
        val row = appsRow ?: return
        row.removeAllViews()
        val pins = DockPins.load(context)
        val pinned = pins.map { it.packageName }.toSet()
        val running = open.map { it.packageName }.toSet()
        pins.forEach { row.addView(appCell(it, pinned = true, running = it.packageName in running)) }
        val others = open.filter { it.packageName !in pinned }
        if (pins.isNotEmpty() && others.isNotEmpty()) row.addView(divider(BobTheme.palette(context).outlineVariant.withAlpha(0.6f)))
        others.forEach { row.addView(appCell(it, pinned = false, running = true)) }
        if (pins.isEmpty() && others.isEmpty() && builtSlim == false) {
            // First run: say how pinning works instead of an empty bar.
            row.addView(TextView(context).apply {
            typeface = com.bobos.shell.ui.Bob.typeface(context)
                text = "Hold an app on Home or in Apps, then tap Pin to bar"
                textSize = Bob.Type.BODY_SMALL
                setTextColor(BobTheme.palette(context).onSurfaceVariant)
                setPadding(dp(Bob.Space.sm.value), 0, dp(Bob.Space.sm.value), 0)
            })
        }
    }

    private fun appCell(app: AppEntry, pinned: Boolean, running: Boolean): View {
        val pal = BobTheme.palette(context)
        val slim = builtSlim == true
        val h = barHeightPx(slim)
        val front = app.packageName == current
        val cell = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(touchPx + dp(Bob.Space.xs.value), h - dp(Bob.Space.sm.value)).apply {
                marginStart = dp(Bob.Space.xxs.value)
                marginEnd = dp(Bob.Space.xxs.value)
            }
            // The app in front sits on a soft tile; the others are bare icons.
            background = android.graphics.drawable.RippleDrawable(
                android.content.res.ColorStateList.valueOf(pal.onSurface.withAlpha(0.12f)),
                if (front) GradientDrawable().apply { cornerRadius = Bob.Radius.MD * density; setColor(pal.onSurface.withAlpha(0.10f)) } else null,
                GradientDrawable().apply { cornerRadius = Bob.Radius.MD * density; setColor(android.graphics.Color.WHITE) },
            )
            contentDescription = app.label
            tooltipText = app.label
            setOnClickListener { launch(app, alternate = false) }
            setOnLongClickListener { v ->
                v.performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS)
                showMenu(v, app, pinned, running)
                true
            }
            // Right mouse button and pen side button: the menu too.
            setOnContextClickListener { v ->
                showMenu(v, app, pinned, running)
                true
            }
        }
        cell.addView(ImageView(context).apply {
            AppCatalog.icon(context, app.packageName)?.let { setImageBitmap(it) }
            val icon = dp((if (slim) Bob.Size.appIconBar else Bob.Size.appIconSmall).value)
            layoutParams = LinearLayout.LayoutParams(icon, icon)
        })
        // Open apps get a small dot; the app in front a short bar in the accent colour.
        cell.addView(View(context).apply {
            val mark = dp(if (front) 14f else 4f)
            background = GradientDrawable().apply { cornerRadius = mark.toFloat(); setColor(if (front) pal.primary else pal.onSurfaceVariant) }
            layoutParams = LinearLayout.LayoutParams(mark, dp(3f)).apply { topMargin = dp(3f) }
            visibility = if (running) View.VISIBLE else View.INVISIBLE
        })
        return cell
    }

    private fun launch(app: AppEntry, alternate: Boolean) {
        closeMenu()
        val window = DockPins.opensInWindow(context) != alternate
        val result = if (window) WindowLauncher.launchSnapped(context, app, Snap.CENTER).map { } else WindowLauncher.launchNormal(context, app)
        result.onFailure { Toast.makeText(context, "Couldn't open ${app.label}", Toast.LENGTH_SHORT).show() }
    }

    // ------------------------------------------------------------ menu

    /** A small menu above [anchor], as its own overlay so it works over any app. */
    private fun showMenu(anchor: View, app: AppEntry, pinned: Boolean, running: Boolean) {
        closeMenu()
        val pal = BobTheme.palette(context)
        val items = buildList<Pair<String, () -> Unit>> {
            add((if (DockPins.opensInWindow(context)) "Open full screen" else "Open in a window") to { launch(app, alternate = true) })
            if (pinned) {
                add("Unpin from bar" to { DockPins.toggle(context, app) })
                val pins = DockPins.load(context)
                val i = pins.indexOfFirst { it.packageName == app.packageName }
                if (i > 0) add("Move left" to { DockPins.move(context, app, -1) })
                if (i in 0 until pins.lastIndex) add("Move right" to { DockPins.move(context, app, +1) })
            } else {
                add("Pin to bar" to { DockPins.toggle(context, app) })
            }
            if (running) add("Close" to { WindowOps.close(context, app.packageName) })
        }
        val panel = object : LinearLayout(context) {
            override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
                if (ev.actionMasked == MotionEvent.ACTION_OUTSIDE) {
                    closeMenu()
                    return false
                }
                return super.dispatchTouchEvent(ev)
            }
        }.apply {
            orientation = LinearLayout.VERTICAL
            background = BobSurfaceDrawable.floating(context, Bob.Radius.MD)
            val pad = dp(Bob.Space.xs.value)
            setPadding(pad, pad, pad, pad)
        }
        panel.addView(TextView(context).apply {
            typeface = com.bobos.shell.ui.Bob.typeface(context)
            text = app.label
            textSize = Bob.Type.BODY_SMALL
            setTextColor(pal.onSurfaceVariant)
            setPadding(dp(Bob.Space.md.value), dp(Bob.Space.sm.value), dp(Bob.Space.md.value), dp(Bob.Space.xs.value))
        })
        items.forEach { (label, action) ->
            panel.addView(TextView(context).apply {
            typeface = com.bobos.shell.ui.Bob.typeface(context)
                text = label
                textSize = Bob.Type.BODY_LARGE
                setTextColor(pal.onSurface)
                gravity = Gravity.CENTER_VERTICAL
                minHeight = touchPx
                setPadding(dp(Bob.Space.md.value), 0, dp(Bob.Space.xl.value), 0)
                background = android.graphics.drawable.RippleDrawable(
                    android.content.res.ColorStateList.valueOf(pal.outlineVariant), null,
                    GradientDrawable().apply { cornerRadius = Bob.Radius.SM * density; setColor(android.graphics.Color.WHITE) },
                )
                setOnClickListener {
                    closeMenu()
                    action()
                }
            })
        }
        // Where the icon really is on screen. (getGlobalVisibleRect is relative to the bar's own
        // window, which put the menu at the top of the screen on the tablet.)
        val loc = IntArray(2).also { anchor.getLocationOnScreen(it) }
        val at = Rect(loc[0], loc[1], loc[0] + anchor.width, loc[1] + anchor.height)
        val screen = wm.currentWindowMetrics.bounds
        val lp = WindowManager.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT,
            ViewGroup.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.BOTTOM or Gravity.START
            x = (at.left - dp(Bob.Space.sm.value)).coerceAtLeast(marginPx)
            y = (screen.height() - at.top + dp(Bob.Space.sm.value)).coerceIn(0, screen.height() / 2)
        }
        if (runCatching { wm.addView(panel, lp) }.isSuccess) menu = panel
    }

    private fun closeMenu() {
        menu?.let { runCatching { wm.removeView(it) } }
        menu = null
    }

    // ------------------------------------------------------------ status

    private fun updateStatus() {
        clock?.text = SimpleDateFormat(if (android.text.format.DateFormat.is24HourFormat(context)) "HH:mm" else "h:mm", Locale.getDefault()).format(Date())
        val b = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val level = b?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
        val scale = b?.getIntExtra(BatteryManager.EXTRA_SCALE, 100) ?: 100
        val charging = (b?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1) == BatteryManager.BATTERY_STATUS_CHARGING
        battery?.text = if (level >= 0) "${level * 100 / scale}%${if (charging) " ⚡" else ""}" else ""
        val count = BobNotificationService.items.value.size
        badge?.apply {
            text = count.toString()
            visibility = if (count > 0) View.VISIBLE else View.GONE
        }
    }

    private fun divider(color: Int) = View(context).apply {
        setBackgroundColor(color)
        layoutParams = LinearLayout.LayoutParams(dp(Bob.Size.stroke.value), dp(Bob.Space.lg.value)).apply {
            marginStart = dp(Bob.Space.sm.value)
            marginEnd = dp(Bob.Space.sm.value)
        }
    }

    private fun iconButton(res: Int, description: String, height: Int, action: () -> Unit) = ImageView(context).apply {
        setImageResource(res)
        setColorFilter(BobTheme.palette(context).onSurface)
        scaleType = ImageView.ScaleType.CENTER_INSIDE
        val pad = dp(Bob.Space.md.value)
        setPadding(pad, 0, pad, 0)
        contentDescription = description
        tooltipText = description
        layoutParams = LinearLayout.LayoutParams(touchPx, height)
        setOnClickListener { action() }
    }

    private fun statusText(color: Int, size: Float) = TextView(context).apply {
            typeface = com.bobos.shell.ui.Bob.typeface(context)
        setTextColor(color)
        textSize = size
        setPadding(dp(Bob.Space.md.value), 0, 0, 0)
        gravity = Gravity.CENTER_VERTICAL
    }
}

/** How long the bar stays after a swipe up while it is hidden over apps. */
private const val PEEK_MS = 4_000L

/** This colour at [alpha] (0..1). */
private fun Int.withAlpha(alpha: Float): Int = (this and 0x00FFFFFF) or ((alpha.coerceIn(0f, 1f) * 255).toInt() shl 24)
