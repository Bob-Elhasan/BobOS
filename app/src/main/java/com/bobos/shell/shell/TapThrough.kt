package com.bobos.shell.shell

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.graphics.Path
import android.view.View
import android.view.WindowManager
import kotlin.math.hypot

/**
 * Bob OS's invisible gesture strips sit on top of other apps. A swipe on one
 * is Bob OS's, but a plain tap belongs to whatever is underneath: the strip
 * steps aside for a moment and the tap is replayed on the app below.
 */
object TapThrough {

    /** Short, nearly still touch: a tap, not a swipe. */
    fun isTap(dx: Float, dy: Float, durationMs: Long, density: Float): Boolean =
        hypot(dx, dy) < 12 * density && durationMs < 450

    fun pass(service: AccessibilityService, view: View, x: Float, y: Float) {
        val wm = service.getSystemService(WindowManager::class.java)
        val lp = view.layoutParams as? WindowManager.LayoutParams ?: return
        val notTouchable = WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
        lp.flags = lp.flags or notTouchable
        runCatching { wm.updateViewLayout(view, lp) }
        val restore = Runnable {
            lp.flags = lp.flags and notTouchable.inv()
            if (view.isAttachedToWindow) runCatching { wm.updateViewLayout(view, lp) }
        }
        val gesture = GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(Path().apply { moveTo(x, y) }, 0, 40))
            .build()
        // One frame for the window manager to let touches through, then tap.
        view.postDelayed({
            val sent = runCatching {
                service.dispatchGesture(
                    gesture,
                    object : AccessibilityService.GestureResultCallback() {
                        override fun onCompleted(g: GestureDescription?) { view.postDelayed(restore, 60) }
                        override fun onCancelled(g: GestureDescription?) { view.post(restore) }
                    },
                    null,
                )
            }.getOrDefault(false)
            if (!sent) view.post(restore)
        }, 32)
    }
}
