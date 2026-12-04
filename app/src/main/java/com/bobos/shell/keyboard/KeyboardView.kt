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
import kotlin.math.abs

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
 * iPad-style full-size keyboard (Bob Glass keyboard spec).
 *
 * - Feedback on touch-down; keys commit on release.
 * - Flick down on a key to type its upper symbol (like iPad).
 * - Touch and hold the space bar, then slide, to move the cursor (trackpad).
 * - Backspace and arrows repeat while held.
 * - Pen and finger behave the same; hover is ignored.
 */
class KeyboardView(context: Context) : View(context) {

    interface Listener {
        fun onKey(key: Key)
        fun onKeyFlick(key: Key.Glyph)
        fun onCursor(dx: Int, dy: Int)
    }

    var listener: Listener? = null

    var state: KeyboardState = KeyboardState()
        set(value) {
            field = value
            invalidate()
        }

    /** True when the window behind is blurred, so the board can be translucent. */
    var translucent: Boolean = false
        set(value) {
            field = value
            invalidate()
        }

    /** Key rows; the service picks iPad (default) or PC. */
    var rows: List<List<Key>> = IpadLayout.rows
        set(value) {
            field = value
            requestLayout()
            onSizeChanged(width, height, width, height)
            invalidate()
        }
    private val density = resources.displayMetrics.density
    private val rowHeightPx = 56f * density
    private val gapPx = 7f * density
    private val padPx = 7f * density
    private val radiusPx = 10f * density
    private val flickPx = 20f * density
    private val trackStepX = 12f * density
    private val trackStepY = 26f * density

    private val keyRects = ArrayList<Pair<RectF, Key>>()
    private val pressed = SparseArray<Key>()
    private val downX = SparseArray<Float>()
    private val downY = SparseArray<Float>()
    private val repeatHandler = Handler(Looper.getMainLooper())

    // Trackpad (space bar) state.
    private var trackpadPointer = -1
    private var trackpadActive = false
    private var trackLastX = 0f
    private var trackLastY = 0f
    private val startTrackpad = Runnable {
        trackpadActive = true
        performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
        invalidate()
    }

    // Material 3 palette from the wallpaper (Gboard-style roles).
    private val pal = com.bobos.shell.ui.BobTheme.palette(context)
    private val bgPaint = Paint()
    private val letterPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = pal.surfaceContainerHighest }
    private val functionPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = pal.secondaryContainer }
    private val pressedLetterPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = pal.outlineVariant }
    private val pressedFunctionPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = pal.outlineVariant }
    private val activePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = pal.primary }
    private val enterPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = pal.primary }
    private val shadowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x00000000 }
    private val letterText = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = pal.onSurface
        textAlign = Paint.Align.CENTER
        textSize = 23f * density
    }
    private val symbolText = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = pal.onSurfaceVariant
        textAlign = Paint.Align.CENTER
        textSize = 13f * density
    }
    private val functionText = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = pal.onSecondaryContainer
        textAlign = Paint.Align.CENTER
        textSize = 15f * density
        letterSpacing = 0.01f
    }
    private val iconText = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = pal.onSecondaryContainer
        textAlign = Paint.Align.CENTER
        textSize = 21f * density
        typeface = Typeface.DEFAULT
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

    private fun isLetterStyle(key: Key) = key is Key.Glyph || (key is Key.Action && key.special == Special.SPACE)

    override fun onDraw(canvas: Canvas) {
        bgPaint.color = pal.surfaceContainer
        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), bgPaint)
        val s = state
        for ((rect, key) in keyRects) {
            val isPressed = (0 until pressed.size()).any { pressed.valueAt(it) === key }
            val active = key is Key.Action && isActive(key.special, s)
            val paint = when {
                active -> activePaint
                key is Key.Action && key.special == Special.ENTER && !isPressed -> enterPaint
                isPressed && isLetterStyle(key) -> pressedLetterPaint
                isPressed -> pressedFunctionPaint
                isLetterStyle(key) -> letterPaint
                else -> functionPaint
            }
            // 1 dp bottom shadow gives keys their physical edge.
            canvas.drawRoundRect(rect.left, rect.top + density, rect.right, rect.bottom + density, radiusPx, radiusPx, shadowPaint)
            canvas.drawRoundRect(rect, radiusPx, radiusPx, paint)
            drawLabel(canvas, rect, key, s, active)
        }
        if (trackpadActive) {
            // Dim the key caps while the space bar works as a trackpad, like iOS.
            canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), Paint().apply { color = 0x66000000 })
        }
    }

    private fun isActive(special: Special, s: KeyboardState) = when (special) {
        Special.SHIFT -> s.shift || s.capsLock
        Special.CAPS -> s.capsLock
        Special.CTRL -> s.ctrl
        Special.ALT -> s.alt
        else -> false
    }

    private fun baseline(rect: RectF, p: Paint, centerY: Float = rect.centerY()) = centerY - (p.descent() + p.ascent()) / 2

    private fun drawLabel(canvas: Canvas, rect: RectF, key: Key, s: KeyboardState, active: Boolean) {
        when (key) {
            is Key.Glyph -> {
                val main = s.language.output(key.base, if (key.base.isLetter()) s.letterShift else s.shift) ?: ""
                // iPad style: symbol on top, main character below. Letters show only the letter.
                val flick = s.language.output(key.base, true)
                val showSymbol = !key.base.isLetter() && flick != null && flick != main && !s.shift
                if (showSymbol) {
                    canvas.drawText(capLabel(flick!!), rect.centerX(), baseline(rect, symbolText, rect.top + rect.height() * 0.3f), symbolText)
                    canvas.drawText(capLabel(main), rect.centerX(), baseline(rect, letterText, rect.top + rect.height() * 0.64f), letterText)
                } else {
                    canvas.drawText(capLabel(main), rect.centerX(), baseline(rect, letterText), letterText)
                    if (s.language != Language.ENGLISH && key.base.isLetter()) {
                        canvas.drawText(key.base.uppercaseChar().toString(), rect.right - 9 * density, rect.top + 14 * density, symbolText)
                    }
                }
            }
            is Key.Action -> {
                val (label, icon) = when (key.special) {
                    Special.SHIFT -> (if (s.capsLock) "⇪" else "⇧") to true
                    Special.CAPS -> "caps lock" to false
                    Special.BACKSPACE -> "⌫" to true
                    Special.ENTER -> "return" to false
                    Special.TAB -> "tab" to false
                    Special.ESC -> "esc" to false
                    Special.CTRL -> "ctrl" to false
                    Special.ALT -> "alt" to false
                    Special.LANG -> "🌐" to true
                    Special.SPACE -> (if (trackpadActive) "" else s.language.displayName) to false
                    Special.LEFT -> "◀" to false
                    Special.RIGHT -> "▶" to false
                    Special.UP -> "▲" to false
                    Special.DOWN -> "▼" to false
                    Special.HIDE -> "⌨" to true
                    Special.EMOJI -> "☺" to true
                }
                val p = if (icon) iconText else functionText
                val base = p.textSize
                // Shrink long labels ("caps lock", "return") to fit narrow keys.
                val maxW = rect.width() - 12 * density
                val w = p.measureText(label)
                if (w > maxW && w > 0f) p.textSize = base * (maxW / w)
                val base0 = p.color
                p.color = if (active || key.special == Special.ENTER) pal.onPrimary else pal.onSecondaryContainer
                canvas.drawText(label, rect.centerX(), baseline(rect, p), p)
                p.color = base0
                p.textSize = base
            }
        }
    }

    private fun keyAt(x: Float, y: Float): Key? {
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

    private fun isSpace(key: Key) = key is Key.Action && key.special == Special.SPACE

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
                downX.put(id, event.getX(index))
                downY.put(id, event.getY(index))
                performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                if (isRepeatable(key)) {
                    listener?.onKey(key)
                    startRepeat(key)
                }
                if (isSpace(key)) {
                    trackpadPointer = id
                    trackLastX = event.getX(index)
                    trackLastY = event.getY(index)
                    repeatHandler.postDelayed(startTrackpad, 350)
                }
                invalidate()
            }
            MotionEvent.ACTION_MOVE -> {
                if (trackpadPointer >= 0) {
                    val i = event.findPointerIndex(trackpadPointer)
                    if (i >= 0) {
                        val x = event.getX(i)
                        val y = event.getY(i)
                        if (!trackpadActive && abs(x - downX.get(trackpadPointer, x)) > trackStepX * 1.5f) {
                            // Dragging the space bar right away also starts the trackpad.
                            repeatHandler.removeCallbacks(startTrackpad)
                            startTrackpad.run()
                        }
                        if (trackpadActive) {
                            val stepsX = ((x - trackLastX) / trackStepX).toInt()
                            val stepsY = ((y - trackLastY) / trackStepY).toInt()
                            if (stepsX != 0 || stepsY != 0) {
                                listener?.onCursor(stepsX, stepsY)
                                trackLastX += stepsX * trackStepX
                                trackLastY += stepsY * trackStepY
                            }
                        }
                    }
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_POINTER_UP -> {
                val key = pressed.get(id)
                pressed.remove(id)
                repeatHandler.removeCallbacksAndMessages(null)
                val wasTrackpad = id == trackpadPointer && trackpadActive
                if (id == trackpadPointer) {
                    trackpadPointer = -1
                    trackpadActive = false
                }
                if (key != null && !isRepeatable(key) && !wasTrackpad) {
                    val dy = event.getY(index) - downY.get(id, event.getY(index))
                    if (key is Key.Glyph && dy > flickPx) listener?.onKeyFlick(key) else listener?.onKey(key)
                }
                invalidate()
            }
            MotionEvent.ACTION_CANCEL -> {
                pressed.clear()
                trackpadPointer = -1
                trackpadActive = false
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
