package com.bobos.shell.assistant

import android.accessibilityservice.AccessibilityService
import android.graphics.Bitmap
import android.view.Display
import androidx.core.graphics.scale
import java.io.ByteArrayOutputStream

/**
 * A picture of the screen taken just before the assistant opens, so the
 * assistant sees the app you were using, not itself.
 */
object ScreenGrab {
    @Volatile
    var last: Bitmap? = null
        private set

    fun clear() {
        last = null
    }

    /** Takes the picture, then calls [done] on the main thread either way. */
    fun capture(service: AccessibilityService, done: () -> Unit) {
        runCatching {
            service.takeScreenshot(
                Display.DEFAULT_DISPLAY,
                service.mainExecutor,
                object : AccessibilityService.TakeScreenshotCallback {
                    override fun onSuccess(result: AccessibilityService.ScreenshotResult) {
                        runCatching {
                            val hb = result.hardwareBuffer
                            val soft = Bitmap.wrapHardwareBuffer(hb, result.colorSpace)?.copy(Bitmap.Config.ARGB_8888, false)
                            hb.close()
                            if (soft != null) {
                                // Long side 1568 px keeps detail while staying inside the image limits.
                                val f = 1568f / maxOf(soft.width, soft.height)
                                last = if (f < 1f) soft.scale((soft.width * f).toInt(), (soft.height * f).toInt()).also { soft.recycle() } else soft
                            }
                        }
                        done()
                    }

                    override fun onFailure(errorCode: Int) = done()
                },
            )
        }.onFailure { done() }
    }

    fun jpeg(b: Bitmap): ByteArray = ByteArrayOutputStream().also { b.compress(Bitmap.CompressFormat.JPEG, 85, it) }.toByteArray()
}
