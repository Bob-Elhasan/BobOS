package com.bobos.shell.lab

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View

/**
 * A focusable pad that logs raw keyboard and pen events: key codes, scan
 * codes, modifier state, pen pressure, tilt, hover distance and buttons.
 * This is how we find the Logo key, the pen double-tap code and what the
 * M-Pencil reports to normal apps.
 */
class InputProbeView(context: Context, private val onLog: (String) -> Unit) : View(context) {

    private val density = resources.displayMetrics.density
    private val hint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFF8A94A3.toInt()
        textSize = 16f * density
        textAlign = Paint.Align.CENTER
    }
    private val ink = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF4F8CFF.toInt() }
    private var dotX = -1f
    private var dotY = -1f
    private var dotR = 0f
    private var lastHoverLog = 0L

    init {
        isFocusable = true
        isFocusableInTouchMode = true
        setBackgroundColor(0xFF161A20.toInt())
    }

    override fun onDraw(canvas: Canvas) {
        canvas.drawText(
            "Tap here, then press keys or use the pen (hover, press, double-tap, buttons)",
            width / 2f, height / 2f, hint,
        )
        if (dotX >= 0) canvas.drawCircle(dotX, dotY, dotR, ink)
    }

    private fun keyLine(prefix: String, e: KeyEvent): String =
        "$prefix ${com.bobos.shell.shell.Bindings.describe(e.keyCode)} (code=${e.keyCode}, scan=${e.scanCode}, meta=0x${Integer.toHexString(e.metaState)}, " +
            "repeat=${e.repeatCount}, char='${e.getUnicodeChar(e.metaState).takeIf { it > 0 }?.toChar() ?: ""}', device=${e.device?.name})"

    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        onLog(keyLine("KEY DOWN", event))
        return true
    }

    override fun onKeyUp(keyCode: Int, event: KeyEvent): Boolean {
        onLog(keyLine("KEY UP  ", event))
        return true
    }

    private fun tool(e: MotionEvent, i: Int) = when (e.getToolType(i)) {
        MotionEvent.TOOL_TYPE_STYLUS -> "stylus"
        MotionEvent.TOOL_TYPE_ERASER -> "eraser"
        MotionEvent.TOOL_TYPE_FINGER -> "finger"
        MotionEvent.TOOL_TYPE_MOUSE -> "mouse"
        else -> "unknown"
    }

    private fun motionLine(e: MotionEvent): String {
        val i = 0
        return "${MotionEvent.actionToString(e.actionMasked)} tool=${tool(e, i)} " +
            "pressure=${"%.3f".format(e.getPressure(i))} tilt=${"%.2f".format(e.getAxisValue(MotionEvent.AXIS_TILT, i))} " +
            "orientation=${"%.2f".format(e.getOrientation(i))} distance=${"%.2f".format(e.getAxisValue(MotionEvent.AXIS_DISTANCE, i))} " +
            "buttons=0x${Integer.toHexString(e.buttonState)} device=${e.device?.name}"
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        requestFocus()
        dotX = event.x
        dotY = event.y
        dotR = 6f * density + 30f * density * event.pressure.coerceIn(0f, 1f)
        if (event.actionMasked != MotionEvent.ACTION_MOVE || event.getToolType(0) != MotionEvent.TOOL_TYPE_FINGER) {
            if (event.actionMasked != MotionEvent.ACTION_MOVE || System.currentTimeMillis() - lastHoverLog > 250) {
                onLog(motionLine(event))
                lastHoverLog = System.currentTimeMillis()
            }
        }
        if (event.actionMasked == MotionEvent.ACTION_UP) dotX = -1f
        invalidate()
        return true
    }

    override fun onGenericMotionEvent(event: MotionEvent): Boolean {
        // Hover events: throttle to keep the log readable.
        val now = System.currentTimeMillis()
        if (event.actionMasked != MotionEvent.ACTION_HOVER_MOVE || now - lastHoverLog > 250) {
            onLog("HOVER " + motionLine(event))
            lastHoverLog = now
        }
        return true
    }
}
