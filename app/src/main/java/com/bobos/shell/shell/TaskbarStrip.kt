package com.bobos.shell.shell

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.os.BatteryManager
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.view.WindowManager
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import com.bobos.shell.R
import com.bobos.shell.home.AppCatalog
import com.bobos.shell.core.AppEntry
import com.bobos.shell.core.Snap
import com.bobos.shell.core.WindowLauncher
import com.bobos.shell.ui.BobTheme
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * The collapsed dock: a thin bar along the bottom while an app is full screen
 * or two apps are side by side. Home and switcher on the left, open apps in
 * the middle, notifications, controls, clock and battery on the right, so the
 * top status bar isn't needed.
 */
class TaskbarStrip(
    private val context: Context,
    private val onHome: () -> Unit,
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
    private var apps: List<AppEntry> = emptyList()

    val isShowing get() = root != null

    private val tick = object : Runnable {
        override fun run() {
            updateStatus()
            handler.postDelayed(this, 20_000)
        }
    }

    private fun dp(v: Float) = (v * density).toInt()

    fun show() {
        if (root != null) return
        val pal = BobTheme.palette(context)
        val bar = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(10f), 0, dp(14f), 0)
            background = GradientDrawable().apply { setColor(pal.surfaceContainer) }
            elevation = dp(4f).toFloat()
        }
        bar.addView(iconButton(R.drawable.ic_dock_home, "Home") { onHome() })
        bar.addView(iconButton(R.drawable.ic_dock_switcher, "App switcher") { onSwitcher() })
        bar.addView(iconButton(R.drawable.ic_bar_assistant, "Assistant") { onAssistant() })
        bar.addView(View(context).apply {
            setBackgroundColor(pal.outlineVariant)
            layoutParams = LinearLayout.LayoutParams(dp(1f), dp(20f)).apply { marginStart = dp(6f); marginEnd = dp(8f) }
        })
        val row = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        appsRow = row
        bar.addView(HorizontalScrollView(context).apply {
            isHorizontalScrollBarEnabled = false
            addView(row)
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f)
        })

        // Right side: notifications (with count), controls, clock, battery.
        val bell = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(iconButton(R.drawable.ic_bar_notifications, "Notifications") { onNotifications() })
            badge = TextView(context).apply {
                textSize = 12f
                setTextColor(pal.onPrimary)
                background = GradientDrawable().apply { cornerRadius = dp(9f).toFloat(); setColor(pal.primary) }
                setPadding(dp(6f), 0, dp(6f), 0)
                visibility = View.GONE
            }
            addView(badge)
        }
        bar.addView(bell)
        bar.addView(iconButton(R.drawable.ic_bar_controls, "Controls") { onControls() })
        clock = statusText(pal.onSurface, 15f).also { bar.addView(it) }
        battery = statusText(pal.onSurfaceVariant, 14f).also { bar.addView(it) }

        val lp = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            dp(40f),
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.BOTTOM
            y = restingY()
        }
        // Only count the bar as shown if the system accepted it.
        if (runCatching { wm.addView(bar, lp) }.isFailure) return
        root = bar
        bar.visibility = if (imeUp) View.GONE else View.VISIBLE
        populate()
        handler.post(tick)
    }

    private var imeUp = false

    /** The on-screen keyboard owns the bottom of the screen while it is up. */
    fun setImeVisible(value: Boolean) {
        imeUp = value
        root?.visibility = if (value) View.GONE else View.VISIBLE
    }

    fun hide() {
        handler.removeCallbacksAndMessages(null)
        root?.let { runCatching { wm.removeView(it) } }
        root = null
    }

    /** New list of open apps and which one is in front. */
    fun update(open: List<AppEntry>, front: String?) {
        apps = open
        current = front
        populate()
    }

    fun onDisplayChanged() {
        if (root == null) return
        hide()
        show()
    }

    private fun restingY(): Int =
        wm.currentWindowMetrics.windowInsets.getInsets(WindowInsets.Type.systemGestures() or WindowInsets.Type.navigationBars()).bottom

    private fun populate() {
        val row = appsRow ?: return
        row.removeAllViews()
        val pal = BobTheme.palette(context)
        apps.forEach { app ->
            val cell = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                layoutParams = LinearLayout.LayoutParams(dp(44f), dp(40f))
                contentDescription = app.label
                tooltipText = app.label
                setOnClickListener { WindowLauncher.launchNormal(context, app) }
                setOnLongClickListener {
                    WindowLauncher.launchSnapped(context, app, Snap.CENTER)
                    true
                }
            }
            cell.addView(ImageView(context).apply {
                AppCatalog.icon(context, app.packageName)?.let { setImageBitmap(it) }
                layoutParams = LinearLayout.LayoutParams(dp(26f), dp(26f))
            })
            cell.addView(View(context).apply {
                background = GradientDrawable().apply { cornerRadius = dp(2f).toFloat(); setColor(pal.primary) }
                layoutParams = LinearLayout.LayoutParams(if (app.packageName == current) dp(16f) else dp(4f), dp(3f)).apply { topMargin = dp(3f) }
                alpha = if (app.packageName == current) 1f else 0.5f
            })
            row.addView(cell)
        }
    }

    private fun updateStatus() {
        clock?.text = SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date())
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

    private fun iconButton(res: Int, description: String, action: () -> Unit) = ImageView(context).apply {
        setImageResource(res)
        setColorFilter(BobTheme.palette(context).onSurface)
        scaleType = ImageView.ScaleType.CENTER_INSIDE
        setPadding(dp(9f), dp(9f), dp(9f), dp(9f))
        contentDescription = description
        tooltipText = description
        layoutParams = LinearLayout.LayoutParams(dp(40f), dp(40f))
        setOnClickListener { action() }
    }

    private fun statusText(color: Int, size: Float) = TextView(context).apply {
        setTextColor(color)
        textSize = size
        setPadding(dp(10f), 0, 0, 0)
        gravity = Gravity.CENTER_VERTICAL
    }
}
