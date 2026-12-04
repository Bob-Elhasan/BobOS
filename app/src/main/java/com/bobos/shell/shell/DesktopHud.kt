package com.bobos.shell.shell

import android.content.Context
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.TextView

/** A short "Desktop 2 ● ○ ○" pill in the middle of the screen when switching desktops. */
object DesktopHud {
    private val handler = Handler(Looper.getMainLooper())
    private var view: View? = null

    fun show(context: Context, index: Int, count: Int) {
        val wm = context.getSystemService(WindowManager::class.java)
        val d = context.resources.displayMetrics.density
        hide(wm)
        val box = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding((28 * d).toInt(), (18 * d).toInt(), (28 * d).toInt(), (16 * d).toInt())
            background = GradientDrawable().apply {
                cornerRadius = 22 * d
                setColor(0xE6202226.toInt())
            }
            elevation = 12 * d
        }
        box.addView(TextView(context).apply {
            text = "Desktop ${index + 1}"
            textSize = 20f
            setTextColor(0xFFFFFFFF.toInt())
            gravity = Gravity.CENTER
        })
        box.addView(LinearLayout(context).apply {
            gravity = Gravity.CENTER
            setPadding(0, (10 * d).toInt(), 0, 0)
            repeat(count) { i ->
                addView(View(context).apply {
                    background = GradientDrawable().apply {
                        shape = GradientDrawable.OVAL
                        setColor(if (i == index) 0xFFFFFFFF.toInt() else 0x59FFFFFF)
                    }
                    layoutParams = LinearLayout.LayoutParams((8 * d).toInt(), (8 * d).toInt()).apply {
                        marginStart = (4 * d).toInt()
                        marginEnd = (4 * d).toInt()
                    }
                })
            }
        })
        val lp = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.CENTER
            windowAnimations = android.R.style.Animation_Toast
        }
        runCatching {
            wm.addView(box, lp)
            view = box
        }
        handler.postDelayed({ hide(wm) }, 1100)
    }

    private fun hide(wm: WindowManager) {
        handler.removeCallbacksAndMessages(null)
        view?.let { runCatching { wm.removeView(it) } }
        view = null
    }
}
