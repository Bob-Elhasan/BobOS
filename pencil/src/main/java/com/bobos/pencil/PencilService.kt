package com.bobos.pencil

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.graphics.Path
import android.os.SystemClock
import android.view.KeyEvent
import android.view.accessibility.AccessibilityEvent

/**
 * Sees key events from every device (this is the only way an app outside the foreground can notice a
 * stylus that reports itself as keys) and runs the action chosen for each key.
 */
class PencilService : AccessibilityService() {

    private var lastKeyAt = 0L

    override fun onAccessibilityEvent(event: AccessibilityEvent?) { /* not used */ }

    override fun onInterrupt() { /* not used */ }

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
        PencilLog.add("Service connected: pencil key events will show here")
    }

    override fun onDestroy() {
        if (instance === this) instance = null
        super.onDestroy()
    }

    /** Next or previous slide: a swipe across the middle of the screen, or a tap near the right/left edge. */
    fun slide(next: Boolean) {
        val dm = resources.displayMetrics
        val w = dm.widthPixels.toFloat()
        val h = dm.heightPixels.toFloat()
        val p = Path()
        val tap = Mappings.slideMode(this) == "tap"
        if (tap) {
            p.moveTo(if (next) w * 0.88f else w * 0.12f, h * 0.5f)
        } else {
            p.moveTo(if (next) w * 0.80f else w * 0.20f, h * 0.5f)
            p.lineTo(if (next) w * 0.20f else w * 0.80f, h * 0.5f)
        }
        send(p, if (tap) 40L else 140L)
    }

    /** Scroll a page: a swipe up (to go down) or down (to go up) through the middle of the screen. */
    fun scroll(down: Boolean) {
        val dm = resources.displayMetrics
        val w = dm.widthPixels.toFloat()
        val h = dm.heightPixels.toFloat()
        val p = Path()
        p.moveTo(w * 0.5f, if (down) h * 0.70f else h * 0.30f)
        p.lineTo(w * 0.5f, if (down) h * 0.30f else h * 0.70f)
        send(p, 220L)
    }

    private fun send(path: Path, durationMs: Long) {
        val g = GestureDescription.Builder().addStroke(GestureDescription.StrokeDescription(path, 0, durationMs)).build()
        val ok = dispatchGesture(g, null, null)
        if (!ok) PencilLog.add("gesture was refused by the system")
    }

    override fun onKeyEvent(event: KeyEvent): Boolean {
        if (event.isLoggable()) {
            if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) {
                val now = SystemClock.uptimeMillis()
                val gap = if (lastKeyAt == 0L) "" else " +${now - lastKeyAt}ms"
                lastKeyAt = now
                PencilLog.add(event.describe() + gap)
                PencilLog.hits.add(KeyHit(event.keyCode, now))
                while (PencilLog.hits.size > 200) PencilLog.hits.removeAt(0)
                PencilLog.seenKeys[event.keyCode] = event.device?.name ?: "unknown device"
            }
            val action = Mappings.get(this, event.keyCode)
            if (action != "none" && event.fromPencil()) {
                // Run on key down; swallow the up too so the foreground app never sees half a key press.
                if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) Mappings.run(this, action)
                return true
            }
        }
        return false
    }

    companion object {
        /** The running service, so the app can try an action without waiting for a pencil press. */
        @Volatile var instance: PencilService? = null
    }
}
