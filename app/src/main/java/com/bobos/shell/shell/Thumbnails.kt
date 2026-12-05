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
    /** Previews by size, not count: at most ~24 MB, oldest dropped first. */
    private val cache = object : LruCache<String, Bitmap>(24 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap) = value.allocationByteCount
    }

    /** Drops every preview (low memory). They come back as apps are used. */
    fun clear() = cache.evictAll()

    /** Copying and shrinking a 2800 x 1840 picture takes several frames: never on the main thread. */
    private val worker = java.util.concurrent.Executors.newSingleThreadExecutor { r -> Thread(r, "bob-thumbs").apply { isDaemon = true } }
    private val main = android.os.Handler(android.os.Looper.getMainLooper())
    private var lastCapture = 0L

    fun get(pkg: String): Bitmap? = cache.get(pkg)

    fun put(pkg: String, b: Bitmap) {
        cache.put(pkg, b)
    }

    /**
     * The whole screen, at most [maxWidth] wide, for the overview. Calls
     * [done] on the main thread with null if the picture couldn't be taken.
     */
    fun captureScreen(service: AccessibilityService, maxWidth: Int = 1200, done: (Bitmap?) -> Unit) {
        val now = SystemClock.uptimeMillis()
        val wait = (lastCapture + 400 - now).coerceAtLeast(0)
        android.os.Handler(service.mainLooper).postDelayed({
            lastCapture = SystemClock.uptimeMillis()
            runCatching {
                service.takeScreenshot(
                    Display.DEFAULT_DISPLAY,
                    worker,
                    object : AccessibilityService.TakeScreenshotCallback {
                        override fun onSuccess(result: AccessibilityService.ScreenshotResult) {
                            val out = runCatching {
                                val hb = result.hardwareBuffer
                                val soft = Bitmap.wrapHardwareBuffer(hb, result.colorSpace)?.copy(Bitmap.Config.ARGB_8888, false)
                                hb.close()
                                soft?.let {
                                    if (it.width <= maxWidth) it
                                    else it.scale(maxWidth, (it.height * (maxWidth.toFloat() / it.width)).toInt()).also { _ -> it.recycle() }
                                }
                            }.getOrNull()
                            main.post { done(out) }
                        }

                        override fun onFailure(errorCode: Int) {
                            main.post { done(null) }
                        }
                    },
                )
            }.onFailure { done(null) }
        }, wait)
    }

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
                worker,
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
                        onDone?.let { main.post(it) }
                    }

                    override fun onFailure(errorCode: Int) {
                        android.util.Log.w("BobOS", "preview for $pkg failed: error $errorCode")
                        onDone?.let { main.post(it) }
                    }
                },
            )
        }.onFailure { onDone?.invoke() }
    }
}
