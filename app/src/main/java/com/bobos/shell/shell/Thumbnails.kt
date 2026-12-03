package com.bobos.shell.shell

import android.accessibilityservice.AccessibilityService
import android.graphics.Bitmap
import android.os.SystemClock
import android.util.LruCache
import android.view.Display
import androidx.core.graphics.scale

/**
 * App previews for the switcher, captured with the accessibility screenshot
 * API when an app is in front. Kept in memory only, never saved or sent.
 * Apps that block screenshots (FLAG_SECURE) get no preview.
 */
object Thumbnails {
    private val cache = LruCache<String, Bitmap>(16)
    private var lastCapture = 0L

    fun get(pkg: String): Bitmap? = cache.get(pkg)

    fun forget(pkg: String) {
        cache.remove(pkg)
    }

    /**
     * [stillValid] is checked when the image arrives: if another app came to
     * the front meanwhile, the image is thrown away instead of being stored
     * under the wrong app.
     */
    fun capture(service: AccessibilityService, pkg: String, stillValid: () -> Boolean = { true }, onDone: (() -> Unit)? = null) {
        val now = SystemClock.uptimeMillis()
        // The platform allows roughly one screenshot every 333 ms.
        if (now - lastCapture < 400) {
            android.util.Log.w("BobOS", "preview for $pkg skipped: too soon")
            onDone?.invoke()
            return
        }
        lastCapture = now
        runCatching {
            service.takeScreenshot(
                Display.DEFAULT_DISPLAY,
                service.mainExecutor,
                object : AccessibilityService.TakeScreenshotCallback {
                    override fun onSuccess(result: AccessibilityService.ScreenshotResult) {
                        runCatching {
                            val hb = result.hardwareBuffer
                            val wrapped = Bitmap.wrapHardwareBuffer(hb, result.colorSpace)
                            val soft = wrapped?.copy(Bitmap.Config.ARGB_8888, false)
                            hb.close()
                            if (soft != null && !stillValid()) {
                                android.util.Log.w("BobOS", "preview for $pkg discarded: app changed")
                                soft.recycle()
                            } else if (soft != null) {
                                val w = 640
                                val h = (soft.height * (w.toFloat() / soft.width)).toInt()
                                cache.put(pkg, soft.scale(w, h))
                                android.util.Log.i("BobOS", "preview for $pkg captured")
                                soft.recycle()
                            }
                        }
                        onDone?.invoke()
                    }

                    override fun onFailure(errorCode: Int) {
                        android.util.Log.w("BobOS", "preview for $pkg failed: error $errorCode")
                        onDone?.invoke()
                    }
                },
            )
        }.onFailure { onDone?.invoke() }
    }
}
