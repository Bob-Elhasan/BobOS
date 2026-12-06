package com.bobos.shell.shell

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.PixelFormat
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.WindowInsets
import android.view.WindowManager
import kotlin.math.abs

/**
 * iPadOS-style gestures on the bottom edge, drawn over Huawei's gesture bar:
 *
 * - short swipe up: show the dock
 * - long swipe up: go home
 * - swipe up and hold: Bob OS app switcher
 * - swipe left or right along the bottom: previous app
 *
 * Back (side edges) stays Huawei's.
 */
class BottomGestures(
    private val context: android.accessibilityservice.AccessibilityService,
    private val onDock: () -> Unit,
    private val onHome: () -> Unit,
    private val onSwitcher: () -> Unit,
    private val onPreviousApp: () -> Unit,
) {
    private val wm = context.getSystemService(WindowManager::class.java)
    private val density = context.resources.displayMetrics.density
    private val handler = Handler(Looper.getMainLooper())
    private var view: View? = null

    fun show() {
        if (view != null) return
        val v = View(context)
        attachTouch(v)
        // The system's gesture navigation takes every touch that starts in its own
        // bottom zone before any overlay sees it. Sit just above that zone instead.
        val system = SystemEdge.bottom(wm, density)
        val height = (28 * density).toInt()
        val lp = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            height,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.BOTTOM
            y = system
        }
        runCatching {
            wm.addView(v, lp)
            view = v
        }
    }

    fun hide() {
        handler.removeCallbacksAndMessages(null)
        view?.let { runCatching { wm.removeView(it) } }
        view = null
    }

    fun refresh() {
        if (view != null) {
            hide()
            show()
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun attachTouch(v: View) {
        var startX = 0f
        var startY = 0f
        var lastMoveY = 0f
        var holdFired = false
        var downAt = 0L
        val holdCheck = Runnable {
            // Finger paused after travelling up far enough: switcher.
            if (startY - lastMoveY > 70 * density) {
                holdFired = true
                v.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                onSwitcher()
            }
        }
        v.setOnTouchListener { _, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    startX = e.rawX
                    startY = e.rawY
                    lastMoveY = e.rawY
                    holdFired = false
                    downAt = e.eventTime
                }
                MotionEvent.ACTION_MOVE -> {
                    if (abs(e.rawY - lastMoveY) > 6 * density) {
                        lastMoveY = e.rawY
                        handler.removeCallbacks(holdCheck)
                        handler.postDelayed(holdCheck, 220)
                    }
                }
                MotionEvent.ACTION_UP -> {
                    handler.removeCallbacks(holdCheck)
                    if (!holdFired) {
                        val up = startY - e.rawY
                        val side = e.rawX - startX
                        when {
                            // A tap belongs to the app underneath: hand it over.
                            TapThrough.isTap(side, up, e.eventTime - downAt, density) -> TapThrough.pass(context, v, e.rawX, e.rawY)
                            abs(side) > 90 * density && up < 50 * density -> onPreviousApp()
                            up > 150 * density -> onHome()
                            up > 16 * density -> onDock()
                        }
                    }
                }
                MotionEvent.ACTION_CANCEL -> handler.removeCallbacks(holdCheck)
            }
            true
        }
    }
}

/** Height of the strip at the bottom where the system's own navigation takes touches. */
internal object SystemEdge {
    fun bottom(wm: WindowManager, density: Float): Int {
        val i = wm.currentWindowMetrics.windowInsets
        val gestures = i.getInsets(WindowInsets.Type.mandatorySystemGestures()).bottom
        val nav = i.getInsets(WindowInsets.Type.navigationBars()).bottom
        // Huawei reports a thin zone but grabs a little more: leave some room.
        return maxOf(gestures, nav, (16 * density).toInt()) + (4 * density).toInt()
    }
}
