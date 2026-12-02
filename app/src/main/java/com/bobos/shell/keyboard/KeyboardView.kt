package com.bobos.shell.keyboard

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.os.Handler
import android.os.Looper
import android.util.SparseArray
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View

/** Keyboard state the view needs to draw key caps. */
data class KeyboardState(
    val language: Language = Language.ENGLISH,
    val shift: Boolean = false,
    val capsLock: Boolean = false,
    val ctrl: Boolean = false,
    val alt: Boolean = false,
) {
    val letterShift: Boolean get() = shift != capsLock
}

/**
 * Canvas-drawn laptop-style keyboard. Multi-touch, with key repeat on
 * Backspace and the arrow keys.
 */
class KeyboardView(context: Context) : View(context) {

    interface Listener {
        fun onKey(key: Key)
    }

    var listener: Listener? = null

    var state: KeyboardState = KeyboardState()
        set(value) {
            field = value
            invalidate()
        }

    private val rows = PcLayout.rows
    private val density = resources.displayMetrics.density
    private val rowHeightPx = 54f * density
    private val gapPx = 5f * density
    private val padPx = 6f * density

    private val keyRects = ArrayList<Pair<RectF, Key>>()
    private val pressed = SparseArray<Key>()
    private val repeatHandler = Handler(Looper.getMainLooper())

    private val bgPaint = Paint().apply { color = 0xFF0E1116.toInt() }
    private val keyPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF1E232B.toInt() }
    private val modPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF161A20.toInt() }
    private val activePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF4F8CFF.toInt() }
    private val pressedPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF39414D.toInt() }
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFFE8ECF2.toInt()
        textAlign = Paint.Align.CENTER
        textSize = 20f * density
    }
    private val smallPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFF8A94A3.toInt()
        textAlign = Paint.Align.LEFT
        textSize = 11f * density
    }
    private val modTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFFB8C0CC.toInt()
        textAlign = Paint.Align.CENTER
        textSize = 14f * density
        typeface = Typeface.DEFAULT_BOLD
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val width = MeasureSpec.getSize(widthMeasureSpec)
        val height = (rows.size * rowHeightPx + (rows.size - 1) * gapPx + padPx * 2).toInt()
        setMeasuredDimension(width, height)
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        keyRects.clear()
        val usable = w - padPx * 2
        rows.forEachIndexed { r, row ->
            val units = row.sumOf { it.width.toDouble() }.toFloat()
            val unitPx = (usable - gapPx * (row.size - 1)) / units
            var x = padPx
            val top = padPx + r * (rowHeightPx + gapPx)
            row.forEach { key ->
                val kw = unitPx * key.width
                keyRects += RectF(x, top, x + kw, top + rowHeightPx) to key
                x += kw + gapPx
            }
        }
    }

    override fun onDraw(canvas: Canvas) {
        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), bgPaint)
        val radius = 8f * density
        val s = state
        for ((rect, key) in keyRects) {
            val isPressed = (0 until pressed.size()).any { pressed.valueAt(it) === key }
            val paint = when {
                isPressed -> pressedPaint
                key is Key.Action && isActive(key.special, s) -> activePaint
                key is Key.Action && key.special != Special.SPACE -> modPaint
                else -> keyPaint
            }
            canvas.drawRoundRect(rect, radius, radius, paint)
            drawLabel(canvas, rect, key, s)
        }
    }

    private fun isActive(special: Special, s: KeyboardState) = when (special) {
        Special.SHIFT -> s.shift
        Special.CAPS -> s.capsLock
        Special.CTRL -> s.ctrl
        Special.ALT -> s.alt
        else -> false
    }

    private fun drawLabel(canvas: Canvas, rect: RectF, key: Key, s: KeyboardState) {
        val cy = rect.centerY() - (textPaint.descent() + textPaint.ascent()) / 2
        when (key) {
            is Key.Glyph -> {
                val main = s.language.output(key.base, if (key.base.isLetter()) s.letterShift else s.shift) ?: ""
                canvas.drawText(capLabel(main), rect.centerX(), cy, textPaint)
                // Secondary hint: the shifted character, or the US letter under a foreign layout.
                val hint = when {
                    s.language != Language.ENGLISH && key.base.isLetter() -> key.base.uppercaseChar().toString()
                    !key.base.isLetter() && !s.shift -> s.language.output(key.base, true) ?: ""
                    else -> ""
                }
                if (hint.isNotEmpty() && hint != main) {
                    canvas.drawText(capLabel(hint), rect.left + 6 * density, rect.top + 14 * density, smallPaint)
                }
            }
            is Key.Action -> {
                val label = when (key.special) {
                    Special.SHIFT -> "⇧ Shift"
                    Special.CAPS -> "Caps"
                    Special.BACKSPACE -> "⌫"
                    Special.ENTER -> "Enter ↵"
                    Special.TAB -> "Tab ⇥"
                    Special.ESC -> "Esc"
                    Special.CTRL -> "Ctrl"
                    Special.ALT -> "Alt"
                    Special.LANG -> "🌐 ${s.language.shortLabel}"
                    Special.SPACE -> s.language.displayName
                    Special.LEFT -> "←"
                    Special.RIGHT -> "→"
                    Special.UP -> "↑"
                    Special.DOWN -> "↓"
                    Special.HIDE -> "⌨↓"
                }
                val p = if (key.special == Special.SPACE) smallPaint.also { it.textAlign = Paint.Align.CENTER } else modTextPaint
                val y = rect.centerY() - (p.descent() + p.ascent()) / 2
                canvas.drawText(label, rect.centerX(), y, p)
                smallPaint.textAlign = Paint.Align.LEFT
            }
        }
    }

    private fun keyAt(x: Float, y: Float): Key? {
        // Generous hit targets: use the nearest key in the touched row.
        var best: Key? = null
        var bestDist = Float.MAX_VALUE
        for ((rect, key) in keyRects) {
            if (y < rect.top - gapPx || y > rect.bottom + gapPx) continue
            val dx = when {
                x < rect.left -> rect.left - x
                x > rect.right -> x - rect.right
                else -> 0f
            }
            if (dx < bestDist) {
                bestDist = dx
                best = key
            }
        }
        return if (bestDist <= gapPx * 2) best else null
    }

    private fun isRepeatable(key: Key) = key is Key.Action && key.special in setOf(
        Special.BACKSPACE, Special.LEFT, Special.RIGHT, Special.UP, Special.DOWN,
    )

    private fun startRepeat(key: Key) {
        val tick = object : Runnable {
            override fun run() {
                listener?.onKey(key)
                repeatHandler.postDelayed(this, 45)
            }
        }
        repeatHandler.postDelayed(tick, 380)
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        val index = event.actionIndex
        val id = event.getPointerId(index)
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN -> {
                val key = keyAt(event.getX(index), event.getY(index)) ?: return true
                pressed.put(id, key)
                performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                if (isRepeatable(key)) {
                    listener?.onKey(key)
                    startRepeat(key)
                }
                invalidate()
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_POINTER_UP -> {
                val key = pressed.get(id)
                pressed.remove(id)
                repeatHandler.removeCallbacksAndMessages(null)
                if (key != null && !isRepeatable(key)) listener?.onKey(key)
                invalidate()
            }
            MotionEvent.ACTION_CANCEL -> {
                pressed.clear()
                repeatHandler.removeCallbacksAndMessages(null)
                invalidate()
            }
        }
        return true
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        repeatHandler.removeCallbacksAndMessages(null)
    }
}
