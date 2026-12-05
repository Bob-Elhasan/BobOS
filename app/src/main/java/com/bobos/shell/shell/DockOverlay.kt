package com.bobos.shell.shell

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.view.WindowManager
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.dynamicanimation.animation.DynamicAnimation
import androidx.dynamicanimation.animation.SpringAnimation
import androidx.dynamicanimation.animation.SpringForce
import com.bobos.shell.InputLog
import com.bobos.shell.core.AppEntry
import com.bobos.shell.core.WindowLauncher
import com.bobos.shell.ui.BobGlass
import com.bobos.shell.ui.GlassDrawable

/**
 * Bob OS dock (docs/PC-MODE.md).
 *
 * Fixed at bottom center, just above Huawei's gesture bar. Pinned apps, a
 * divider, then recently opened apps. Auto-hides over apps; a thin reveal
 * strip above the gesture bar brings it back on touch, pen hover or mouse
 * hover.
 *
 * Tap: open (full screen or window, per setting). Long-press, right-click or
 * pen button: open the other way.
 */
class DockOverlay(private val context: Context, private val onSwitcher: () -> Unit) {

    private val wm = context.getSystemService(WindowManager::class.java)
    private val density = context.resources.displayMetrics.density
    private val handler = Handler(Looper.getMainLooper())

    private var root: DockLayout? = null
    private var params: WindowManager.LayoutParams? = null
    private var strip: View? = null
    private var stripParams: WindowManager.LayoutParams? = null

    private var cascade = 0
    private var visible = true
    private var foregroundPkg: String? = null
    private var onHome = true
    private val hideRunnable = Runnable { hideDock() }

    val isShowing: Boolean get() = root != null

    // ----------------------------------------------------------- lifecycle

    fun show() {
        if (root != null) {
            refresh()
            return
        }
        RecentApps.seedFromUsage(context)
        val layout = DockLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            val padH = (18 * density).toInt()
            val padV = (12 * density).toInt()
            setPadding(padH, padV, padH, padV)
            minimumWidth = (context.resources.displayMetrics.widthPixels * DockPins.widthFraction(context)).toInt()
        }
        val lp = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
            y = restingY()
        }
        populate(layout)
        // If the system refuses the window, stay hidden instead of crashing the shell.
        if (runCatching { wm.addView(layout, lp) }.isFailure) return
        root = layout
        params = lp
        applyGlass(layout)
        visible = true
        addStrip()
        scheduleAutoHide()
    }

    fun hide() {
        handler.removeCallbacksAndMessages(null)
        springs.values.forEach { it.cancel() }
        springs.clear()
        root?.let { runCatching { wm.removeView(it) } }
        strip?.let { runCatching { wm.removeView(it) } }
        root = null
        strip = null
    }

    fun refresh() {
        root?.let {
            it.removeAllViews()
            populate(it)
        }
        updateStrip()
        if (DockPins.hideMode(context) == DockHideMode.ALWAYS_SHOW) revealDock() else scheduleAutoHide()
    }

    /** Called by the shell service when another app comes to the front. */
    fun onForeground(pkg: String, isHome: Boolean) {
        foregroundPkg = pkg
        onHome = isHome
        if (root == null) return
        refresh()
        if (isHome && DockPins.hideMode(context) != DockHideMode.ALWAYS_HIDE) revealDock(keep = true)
        else if (shouldAutoHide()) scheduleAutoHide(250)
    }

    /** After rotation: back to bottom center, above the gesture bar. */
    fun onDisplayChanged() {
        val p = params ?: return
        val r = root ?: return
        p.x = 0
        p.y = restingY()
        runCatching { wm.updateViewLayout(r, p) }
        updateStrip()
    }

    private var imeUp = false
    private var suppressed = false

    /** A full-screen sheet is open on Home: step aside, come back when it closes. */
    fun setSuppressed(value: Boolean) {
        if (suppressed == value) return
        suppressed = value
        if (value) {
            handler.removeCallbacks(hideRunnable)
            hideDock()
        } else if (!shouldAutoHide()) {
            revealDock(keep = true)
        }
    }

    /** The on-screen keyboard is up: get out of its way, come back after. */
    fun setImeVisible(visible: Boolean) {
        imeUp = visible
        if (visible) {
            handler.removeCallbacks(hideRunnable)
            hideDock()
        } else if (!shouldAutoHide()) {
            revealDock()
        }
    }

    /** Short swipe up from the bottom edge. Stays until you tap elsewhere or open something. */
    fun revealFromGesture() {
        if (root == null) show()
        revealDock(keep = false)
        scheduleAutoHide(5000)
    }

    /** For the "Show or hide the dock" pen or key action while the dock is enabled. */
    fun toggleVisible() = if (visible) hideDock() else revealDock(keep = true)

    // ------------------------------------------------------------- layout

    private fun restingY(): Int {
        val insets = wm.currentWindowMetrics.windowInsets.getInsets(
            WindowInsets.Type.systemGestures() or WindowInsets.Type.navigationBars(),
        )
        return insets.bottom + (8 * density).toInt()
    }

    /** Material 3 surface: tonal container from the wallpaper palette, 28 dp corners, soft shadow. */
    private fun applyGlass(layout: LinearLayout) {
        val pal = com.bobos.shell.ui.BobTheme.palette(context)
        layout.background = GradientDrawable().apply {
            cornerRadius = 28 * density
            setColor(pal.surfaceContainerHigh)
        }
        layout.elevation = 6 * density
        layout.outlineProvider = android.view.ViewOutlineProvider.BACKGROUND
        layout.clipToOutline = false
    }

    /** Home and app switcher buttons at the start of the dock (vector icons). */
    private fun systemButton(iconRes: Int, description: String, action: () -> Unit): View = ImageView(context).apply {
        setImageResource(iconRes)
        setColorFilter(com.bobos.shell.ui.BobTheme.palette(context).onSurface)
        scaleType = ImageView.ScaleType.CENTER_INSIDE
        val pad = (DockPins.iconSizeDp(context) * 0.26f * density).toInt()
        setPadding(pad, pad, pad, pad)
        alpha = 0.92f
        contentDescription = description
        tooltipText = description
        val size = (DockPins.iconSizeDp(context) * density).toInt()
        layoutParams = LinearLayout.LayoutParams(size, size).apply { marginEnd = (10 * density).toInt() }
        setOnClickListener {
            action()
            scheduleAutoHide()
        }
    }

    private fun populate(layout: LinearLayout) {
        layout.minimumWidth = (context.resources.displayMetrics.widthPixels * DockPins.widthFraction(context)).toInt()
        layout.addView(systemButton(com.bobos.shell.R.drawable.ic_dock_home, "Home") {
            (context as? android.accessibilityservice.AccessibilityService)
                ?.performGlobalAction(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_HOME)
        })
        layout.addView(systemButton(com.bobos.shell.R.drawable.ic_dock_switcher, "App switcher") { onSwitcher() })
        layout.addView(systemButton(com.bobos.shell.R.drawable.ic_bar_assistant, "Assistant") {
            (context as? BobShellService)?.openAssistant() ?: com.bobos.shell.assistant.AssistantActivity.open(context)
        })
        layout.addView(View(context).apply {
            background = GradientDrawable().apply { setColor(com.bobos.shell.ui.BobTheme.palette(context).outlineVariant) }
            layoutParams = LinearLayout.LayoutParams((1 * density).toInt(), (32 * density).toInt()).apply {
                marginStart = (2 * density).toInt()
                marginEnd = (10 * density).toInt()
            }
        })
        val pinned = DockPins.load(context)
        val recents = if (DockPins.showRecents(context)) RecentApps.forDock(context, pinned.map { it.packageName }.toSet()) else emptyList()
        if (pinned.isEmpty() && recents.isEmpty()) {
            layout.addView(TextView(context).apply {
                text = "Pin apps in Bob OS → Window Lab"
                setTextColor(com.bobos.shell.ui.BobTheme.palette(context).onSurfaceVariant)
                setPadding((8 * density).toInt(), (10 * density).toInt(), (8 * density).toInt(), (10 * density).toInt())
            })
            return
        }
        pinned.forEach { layout.addView(iconView(it)) }
        if (pinned.isNotEmpty() && recents.isNotEmpty()) {
            layout.addView(View(context).apply {
                background = GradientDrawable().apply { setColor(com.bobos.shell.ui.BobTheme.palette(context).outlineVariant) }
                layoutParams = LinearLayout.LayoutParams((1 * density).toInt(), (32 * density).toInt()).apply {
                    marginStart = (4 * density).toInt()
                    marginEnd = (10 * density).toInt()
                }
            })
        }
        recents.forEach { layout.addView(iconView(it)) }
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun iconView(app: AppEntry): View {
        val icon = (DockPins.iconSizeDp(context) * density).toInt()
        val cell = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                marginEnd = (10 * density).toInt()
            }
            contentDescription = app.label
            tooltipText = app.label
        }
        val image = ImageView(context).apply {
            if (com.bobos.shell.home.Shortcuts.isShortcut(app.packageName)) {
                com.bobos.shell.home.AppCatalog.icon(context, app.packageName)?.let { setImageBitmap(it) }
            } else {
                runCatching { setImageDrawable(context.packageManager.getApplicationIcon(app.packageName)) }
            }
            layoutParams = LinearLayout.LayoutParams(icon, icon)
        }
        val dot = View(context).apply {
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(com.bobos.shell.ui.BobTheme.palette(context).primary)
            }
            val size = (4 * density).toInt()
            layoutParams = LinearLayout.LayoutParams(size, size).apply { topMargin = (3 * density).toInt() }
            visibility = if (app.packageName == foregroundPkg) View.VISIBLE else View.INVISIBLE
        }
        cell.addView(image)
        cell.addView(dot)

        // Feedback on touch-down, like iOS.
        cell.setOnTouchListener { _, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> image.animate().scaleX(0.9f).scaleY(0.9f).setDuration(90).start()
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> image.animate().scaleX(1f).scaleY(1f).setDuration(160).start()
            }
            false
        }
        // Mouse and pen hover magnify the icon.
        cell.setOnHoverListener { _, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_HOVER_ENTER -> image.animate().scaleX(1.12f).scaleY(1.12f).setDuration(120).start()
                MotionEvent.ACTION_HOVER_EXIT -> image.animate().scaleX(1f).scaleY(1f).setDuration(160).start()
            }
            false
        }
        cell.setOnClickListener { open(app, alternate = false) }
        // Hold and drag to reorder; drop a recent app among the pinned ones to pin it.
        cell.setOnLongClickListener { v ->
            handler.removeCallbacks(hideRunnable)
            v.performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS)
            v.startDragAndDrop(
                android.content.ClipData.newPlainText("bobos-dock", app.packageName),
                View.DragShadowBuilder(image),
                app,
                0,
            )
            image.alpha = 0.35f
            true
        }
        cell.setOnDragListener { _, e ->
            when (e.action) {
                android.view.DragEvent.ACTION_DRAG_STARTED -> true
                android.view.DragEvent.ACTION_DRAG_ENTERED -> {
                    image.animate().scaleX(1.15f).scaleY(1.15f).setDuration(120).start()
                    true
                }
                android.view.DragEvent.ACTION_DRAG_EXITED -> {
                    image.animate().scaleX(1f).scaleY(1f).setDuration(120).start()
                    true
                }
                android.view.DragEvent.ACTION_DROP -> {
                    val dragged = e.localState as? AppEntry
                    if (dragged != null && dragged.packageName != app.packageName) DockPins.moveBefore(context, dragged, app)
                    true
                }
                android.view.DragEvent.ACTION_DRAG_ENDED -> {
                    image.alpha = 1f
                    image.animate().scaleX(1f).scaleY(1f).setDuration(120).start()
                    if (e.result) handler.post { refresh() }
                    true
                }
                else -> true
            }
        }
        // Right mouse button and pen side button.
        cell.setOnContextClickListener {
            open(app, alternate = true)
            true
        }
        return cell
    }

    // -------------------------------------------------------------- launch

    private fun open(app: AppEntry, alternate: Boolean) {
        val window = DockPins.opensInWindow(context) != alternate
        val result = if (window) openWindow(app) else WindowLauncher.launchNormal(context, app).map { "full screen" }
        InputLog.add("DOCK ${app.label}: ${result.getOrElse { "failed: ${it.message}" }}")
        result.onFailure { Toast.makeText(context, "Couldn't open ${app.label}", Toast.LENGTH_SHORT).show() }
        scheduleAutoHide()
    }

    private fun openWindow(app: AppEntry): Result<String> {
        val m = context.resources.displayMetrics
        val w = (m.widthPixels * 0.55f).toInt()
        val h = (m.heightPixels * 0.62f).toInt()
        val step = (48 * density).toInt()
        val left = (m.widthPixels * 0.08f).toInt() + (cascade % 6) * step
        val top = (m.heightPixels * 0.06f).toInt() + (cascade % 6) * step
        cascade++
        return WindowLauncher.launchFreeform(context, app, Rect(left, top, left + w, top + h))
    }

    // ----------------------------------------------------------- auto-hide

    private fun shouldAutoHide(): Boolean = when (DockPins.hideMode(context)) {
        DockHideMode.ALWAYS_SHOW -> false
        DockHideMode.OVER_APPS -> !onHome
        DockHideMode.ALWAYS_HIDE -> true
    }

    private fun scheduleAutoHide(delayMs: Long = 2200) {
        handler.removeCallbacks(hideRunnable)
        if (shouldAutoHide()) handler.postDelayed(hideRunnable, delayMs)
    }

    /** One running spring per property: a new move replaces the old one instead of fighting it. */
    private val springs = HashMap<DynamicAnimation.ViewProperty, SpringAnimation>()

    private fun spring(view: View, property: DynamicAnimation.ViewProperty, target: Float, end: (() -> Unit)? = null) {
        springs.remove(property)?.cancel()
        SpringAnimation(view, property, target).apply {
            springs[property] = this
            spring = SpringForce(target).setDampingRatio(BobGlass.springDefault.damping).setStiffness(BobGlass.springDefault.stiffness)
            if (end != null) addEndListener { _, canceled, _, _ -> if (!canceled) end() }
            start()
        }
    }

    private fun setTouchable(touchable: Boolean) {
        val p = params ?: return
        val r = root ?: return
        p.flags = if (touchable) {
            p.flags and WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE.inv()
        } else {
            p.flags or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
        }
        runCatching { wm.updateViewLayout(r, p) }
    }

    private fun hideDock() {
        val r = root ?: return
        if (!visible) return
        visible = false
        val distance = r.height + restingY() + 12 * density
        spring(r, DynamicAnimation.TRANSLATION_Y, distance) { if (!visible) setTouchable(false) }
        spring(r, DynamicAnimation.ALPHA, 0f)
    }

    private fun revealDock(keep: Boolean = false) {
        val r = root ?: return
        if (imeUp || suppressed) return
        handler.removeCallbacks(hideRunnable)
        if (!visible) {
            visible = true
            setTouchable(true)
            spring(r, DynamicAnimation.TRANSLATION_Y, 0f)
            spring(r, DynamicAnimation.ALPHA, 1f)
        }
        if (!keep) scheduleAutoHide(2800)
    }

    /** Thin reveal strip just above the gesture bar; only exists when auto-hide is on. */
    @SuppressLint("ClickableViewAccessibility")
    private fun addStrip() {
        // Replaced by Bob OS bottom gestures: a short swipe up reveals the dock.
        if (true) return
        if (DockPins.hideMode(context) == DockHideMode.ALWAYS_SHOW || strip != null) return
        val v = View(context)
        val lp = WindowManager.LayoutParams(
            (context.resources.displayMetrics.widthPixels * 0.5f).toInt(),
            (8 * density).toInt(),
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
            y = restingY() - (8 * density).toInt()
        }
        v.setOnTouchListener { _, e ->
            if (e.actionMasked == MotionEvent.ACTION_DOWN) revealDock()
            true
        }
        v.setOnHoverListener { _, e ->
            if (e.actionMasked == MotionEvent.ACTION_HOVER_ENTER) revealDock()
            true
        }
        strip = v
        stripParams = lp
        runCatching { wm.addView(v, lp) }
    }

    private fun updateStrip() {
        if (true) {
            strip?.let { runCatching { wm.removeView(it) } }
            strip = null
            return
        }
        if (strip == null) {
            if (root != null) addStrip()
            return
        }
        val p = stripParams ?: return
        p.width = (context.resources.displayMetrics.widthPixels * 0.5f).toInt()
        p.y = restingY() - (8 * density).toInt()
        strip?.let { runCatching { wm.updateViewLayout(it, p) } }
    }

    /** Any interaction with the dock keeps it up. */
    private inner class DockLayout(context: Context) : LinearLayout(context) {
        override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
            // Tap anywhere else while the dock floats over an app: it gets out of the way.
            if (ev.actionMasked == MotionEvent.ACTION_OUTSIDE) {
                if (shouldAutoHide()) hideDock()
                return false
            }
            handler.removeCallbacks(hideRunnable)
            if (ev.actionMasked == MotionEvent.ACTION_UP || ev.actionMasked == MotionEvent.ACTION_CANCEL) scheduleAutoHide(2800)
            return super.dispatchTouchEvent(ev)
        }

        override fun dispatchGenericMotionEvent(ev: MotionEvent): Boolean {
            when (ev.actionMasked) {
                MotionEvent.ACTION_HOVER_ENTER, MotionEvent.ACTION_HOVER_MOVE -> handler.removeCallbacks(hideRunnable)
                MotionEvent.ACTION_HOVER_EXIT -> scheduleAutoHide(1500)
            }
            return super.dispatchGenericMotionEvent(ev)
        }
    }
}

enum class DockHideMode(val label: String) {
    ALWAYS_SHOW("Always show"),
    OVER_APPS("Auto-hide over apps"),
    ALWAYS_HIDE("Auto-hide everywhere"),
}

/** Dock settings and pinned apps. */
object DockPins {
    private const val FILE = "bob_dock"
    private const val KEY = "pins"
    private const val ENABLED = "enabled"
    private const val HIDE_MODE = "hide_mode"
    private const val WINDOWS = "open_in_window"
    private const val ICON_SIZE = "icon_size"
    private const val WIDTH = "width_fraction"
    private const val RECENTS = "show_recents"

    fun load(context: Context): List<AppEntry> =
        context.getSharedPreferences(FILE, Context.MODE_PRIVATE).getString(KEY, "")!!
            .split("\n").filter { it.isNotBlank() }.mapNotNull { line ->
                val parts = line.split("|")
                if (parts.size == 3) AppEntry(parts[0], parts[1], parts[2]) else null
            }

    fun isPinned(context: Context, app: AppEntry) = load(context).any { it.packageName == app.packageName }

    fun toggle(context: Context, app: AppEntry) {
        val current = load(context).toMutableList()
        if (current.removeAll { it.packageName == app.packageName }.not()) current += app
        context.getSharedPreferences(FILE, Context.MODE_PRIVATE).edit()
            .putString(KEY, current.joinToString("\n") { "${it.label}|${it.packageName}|${it.activity}" })
            .apply()
    }

    /** Moves [app] to just before [target]; pins it if it wasn't pinned. */
    fun moveBefore(context: Context, app: AppEntry, target: AppEntry) {
        val list = load(context).filter { it.packageName != app.packageName }.toMutableList()
        val i = list.indexOfFirst { it.packageName == target.packageName }
        if (i < 0) list += app else list.add(i, app)
        context.getSharedPreferences(FILE, Context.MODE_PRIVATE).edit()
            .putString(KEY, list.joinToString("\n") { "${it.label}|${it.packageName}|${it.activity}" })
            .apply()
    }

    fun isDockEnabled(context: Context) =
        context.getSharedPreferences(FILE, Context.MODE_PRIVATE).getBoolean(ENABLED, false)

    fun setDockEnabled(context: Context, enabled: Boolean) {
        context.getSharedPreferences(FILE, Context.MODE_PRIVATE).edit().putBoolean(ENABLED, enabled).apply()
    }

    fun hideMode(context: Context): DockHideMode {
        val name = context.getSharedPreferences(FILE, Context.MODE_PRIVATE).getString(HIDE_MODE, null)
        return DockHideMode.entries.firstOrNull { it.name == name } ?: DockHideMode.OVER_APPS
    }

    fun setHideMode(context: Context, mode: DockHideMode) {
        context.getSharedPreferences(FILE, Context.MODE_PRIVATE).edit().putString(HIDE_MODE, mode.name).apply()
    }

    /** Back to default dock look; pinned apps stay. */
    fun resetLook(context: Context) {
        context.getSharedPreferences(FILE, Context.MODE_PRIVATE).edit()
            .remove(ICON_SIZE).remove(WIDTH).remove(RECENTS).remove(HIDE_MODE).remove(WINDOWS).apply()
    }

    /** Dock icon size in dp. Default 56 (large, easy for finger and pen). */
    fun iconSizeDp(context: Context) = context.getSharedPreferences(FILE, Context.MODE_PRIVATE).getInt(ICON_SIZE, 56)

    fun setIconSizeDp(context: Context, dp: Int) =
        context.getSharedPreferences(FILE, Context.MODE_PRIVATE).edit().putInt(ICON_SIZE, dp).apply()

    /** Minimum dock width as a share of the screen. Default 0.5. */
    fun widthFraction(context: Context) = context.getSharedPreferences(FILE, Context.MODE_PRIVATE).getFloat(WIDTH, 0.5f)

    fun setWidthFraction(context: Context, f: Float) =
        context.getSharedPreferences(FILE, Context.MODE_PRIVATE).edit().putFloat(WIDTH, f).apply()

    fun showRecents(context: Context) = context.getSharedPreferences(FILE, Context.MODE_PRIVATE).getBoolean(RECENTS, true)

    fun setShowRecents(context: Context, v: Boolean) =
        context.getSharedPreferences(FILE, Context.MODE_PRIVATE).edit().putBoolean(RECENTS, v).apply()

    /** Default: full screen. Long-press, right-click or pen button opens the other way. */
    fun opensInWindow(context: Context) =
        context.getSharedPreferences(FILE, Context.MODE_PRIVATE).getBoolean(WINDOWS, false)

    fun setOpensInWindow(context: Context, value: Boolean) {
        context.getSharedPreferences(FILE, Context.MODE_PRIVATE).edit().putBoolean(WINDOWS, value).apply()
    }
}
