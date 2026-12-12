package com.bobos.pencil

import android.accessibilityservice.AccessibilityService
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
        PencilLog.add("Service connected: pencil key events will show here")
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
}
