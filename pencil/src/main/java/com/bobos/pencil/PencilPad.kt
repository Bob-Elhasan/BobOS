package com.bobos.pencil

import android.content.Context
import android.view.InputDevice
import android.view.MotionEvent
import android.view.View

/**
 * A blank area that reports everything a stylus does inside it: pressure, tilt, hover height,
 * and which barrel buttons are down. Fingers are reported too so the two can be told apart.
 */
class PencilPad(
    context: Context,
    private val onLive: (String) -> Unit,
    private val onNote: (String) -> Unit,
) : View(context) {

    private var lastButtons = 0
    private var lastTool = -1
    private val seenButtons = linkedSetOf<String>()

    init {
        setBackgroundColor(0xFF151B2B.toInt())
        isFocusable = true
    }

    override fun onTouchEvent(e: MotionEvent): Boolean { report(e, "touch"); return true }

    override fun onGenericMotionEvent(e: MotionEvent): Boolean { report(e, "hover"); return true }

    private fun toolName(t: Int) = when (t) {
        MotionEvent.TOOL_TYPE_STYLUS -> "STYLUS"
        MotionEvent.TOOL_TYPE_ERASER -> "ERASER"
        MotionEvent.TOOL_TYPE_FINGER -> "FINGER"
        MotionEvent.TOOL_TYPE_MOUSE -> "MOUSE"
        else -> "UNKNOWN($t)"
    }

    private fun buttonNames(b: Int): String {
        if (b == 0) return "none"
        val out = mutableListOf<String>()
        if (b and MotionEvent.BUTTON_STYLUS_PRIMARY != 0) out += "STYLUS_PRIMARY"
        if (b and MotionEvent.BUTTON_STYLUS_SECONDARY != 0) out += "STYLUS_SECONDARY"
        if (b and MotionEvent.BUTTON_PRIMARY != 0) out += "PRIMARY"
        if (b and MotionEvent.BUTTON_SECONDARY != 0) out += "SECONDARY"
        if (b and MotionEvent.BUTTON_TERTIARY != 0) out += "TERTIARY"
        if (b and MotionEvent.BUTTON_BACK != 0) out += "BACK"
        if (b and MotionEvent.BUTTON_FORWARD != 0) out += "FORWARD"
        return out.joinToString("+")
    }

    private fun report(e: MotionEvent, kind: String) {
        val tool = e.getToolType(0)
        val btn = e.buttonState
        val act = MotionEvent.actionToString(e.actionMasked)
        val tilt = Math.toDegrees(e.getAxisValue(MotionEvent.AXIS_TILT).toDouble())
        val line = "$kind $act ${toolName(tool)} buttons=${buttonNames(btn)} " +
            "pressure=${"%.2f".format(e.pressure)} tilt=${"%.0f".format(tilt)}deg " +
            "hoverDist=${"%.2f".format(e.getAxisValue(MotionEvent.AXIS_DISTANCE))} " +
            "dev='${e.device?.name ?: "?"}'"
        onLive(line)

        val significant = e.actionMasked != MotionEvent.ACTION_MOVE && e.actionMasked != MotionEvent.ACTION_HOVER_MOVE
        if (btn != lastButtons) {
            onNote("BUTTONS changed ${buttonNames(lastButtons)} -> ${buttonNames(btn)} during $kind $act ${toolName(tool)}")
            lastButtons = btn
        }
        if (tool != lastTool) {
            onNote("TOOL changed to ${toolName(tool)} (device '${e.device?.name}', sources 0x${Integer.toHexString(e.source)})")
            lastTool = tool
        }
        if (significant && tool == MotionEvent.TOOL_TYPE_STYLUS && e.actionMasked in listOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP, MotionEvent.ACTION_HOVER_ENTER, MotionEvent.ACTION_HOVER_EXIT)) {
            val key = "$kind $act btn=${buttonNames(btn)}"
            if (seenButtons.add(key)) onNote("first time seen: $key")
        }
    }

    companion object {
        /** All input devices the tablet knows about, with whether they claim to be a stylus. */
        fun devices(): List<String> {
            val out = mutableListOf<String>()
            for (id in InputDevice.getDeviceIds().toList()) {
                val d = InputDevice.getDevice(id) ?: continue
                val stylus = (d.sources and InputDevice.SOURCE_STYLUS) == InputDevice.SOURCE_STYLUS
                out += "${d.name} id=${d.id} vendor=${d.vendorId} product=${d.productId} stylus=$stylus " +
                    "keyboard=${d.keyboardType} sources=0x${Integer.toHexString(d.sources)}"
            }
            return out
        }
    }
}
