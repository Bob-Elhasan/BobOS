package com.bobos.shell.keyboard

import android.annotation.SuppressLint
import android.content.Context
import android.content.res.Configuration
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import com.bobos.shell.ui.Bob
import com.bobos.shell.ui.BobTheme
import kotlin.math.abs
import kotlin.math.hypot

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
 * iPad-style full-size keyboard, drawn with the Bob OS Material surfaces.
 *
 * - Feedback on touch-down; a key commits on release, or as soon as another
 *   finger lands, so letters always come out in the order fingers went down.
 * - Flick down on a key to type its upper symbol (like iPad).
 * - Hold a key to open its alternates above it; slide to pick, release to type.
 * - Touch and hold the space bar, then slide, to move the cursor (trackpad).
 * - Backspace and arrows repeat while held, faster over time; backspace
 *   deletes whole words after a moment.
 * - Pen and finger behave the same; hover is ignored.
 */
class KeyboardView(context: Context) : View(context) {

    interface Listener {
        fun onKey(key: Key)
        fun onKeyFlick(key: Key.Glyph)
        fun onCursor(dx: Int, dy: Int)

        /** Types an arbitrary string: a long-press alternate. */
        fun onText(text: String)

        /** Backspace has been held for a while: delete the word before the cursor. */
        fun onDeleteWord() = onKey(Key.Action(Special.BACKSPACE))
    }

    var listener: Listener? = null

    /** Light tick on key down. The system setting for touch vibration still applies. */
    var hapticsEnabled = true

    /** Where the long-press alternates are drawn: an overlay covering the whole keyboard window. */
    var popupHost: KeyPopupView? = null

    var state: KeyboardState = KeyboardState()
        set(value) {
            field = value
            invalidate()
        }

    /** Key rows; the service picks iPad (default) or PC. */
    var rows: List<List<Key>> = IpadLayout.rows
        set(value) {
            field = value
            cancelTouches()
            requestLayout()
            onSizeChanged(width, height, width, height)
            invalidate()
        }
    private val density = resources.displayMetrics.density
    private val rowHeightPx = 56f * density
    private val gapPx = Bob.Space.sm.value * density
    private val padPx = Bob.Space.sm.value * density
    private val radiusPx = Bob.Radius.SM * density
    private val flickPx = 20f * density
    private val trackStepX = 12f * density
    private val trackStepY = 26f * density

    private val slopPx = Bob.Space.sm.value * density
    private val popupCellPx = Bob.Size.touch.value * density
    private val popupPadPx = Bob.Space.xs.value * density

    /** One finger or pen on the keyboard, from down to up. */
    private class Touch(val id: Int, val key: Key, val rect: RectF, val downX: Float, val downY: Float) {
        var x = downX
        var y = downY
        /** Already typed (another finger landed while this one was still down); its release does nothing. */
        var done = false
        /** Moved down past the flick distance at some point, so a long press no longer applies. */
        var flicked = false
        var repeat: Runnable? = null
        var longPress: Runnable? = null
        /** The open alternates popup, if any, the chosen cell (-1: none) and the popup's left edge. */
        var alternates: List<String>? = null
        var choice = -1
        var popupLeft = 0f
    }

    private val keyRects = ArrayList<Pair<RectF, Key>>()
    /** Active touches, in the order they went down. */
    private val touches = ArrayList<Touch>()
    private val repeatHandler = Handler(Looper.getMainLooper())

    // Trackpad (space bar) state.
    private var trackpadPointer = -1
    private var trackpadActive = false
    private var trackLastX = 0f
    private var trackLastY = 0f
    private val startTrackpad = Runnable {
        trackpadActive = true
        if (hapticsEnabled) performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
        invalidate()
    }

    // Material 3 roles: the board sits on the lowest container, letter keys on the
    // highest, function keys one step down, the action key takes the accent.
    private lateinit var pal: BobTheme.Palette
    private val bgPaint = Paint()
    private val letterPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val functionPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val pressedPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val enterPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val scrimPaint = Paint()
    // Legends scale with the key height.
    private val letterText = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        textSize = rowHeightPx * 0.4f
    }
    private val symbolText = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        textSize = Bob.Type.BODY_SMALL * density
    }
    private val functionText = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        textSize = Bob.Type.BODY_LARGE * density
        letterSpacing = 0.01f
    }
    private val iconText = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        textSize = rowHeightPx * 0.375f
        typeface = Typeface.DEFAULT
    }

    init {
        applyPalette()
    }

    /** Reads the theme colors again; called at start and when light/dark changes. */
    private fun applyPalette() {
        pal = BobTheme.palette(context)
        bgPaint.color = pal.surfaceContainerLow
        letterPaint.color = pal.surfaceContainerHighest
        functionPaint.color = pal.surfaceContainerHigh
        pressedPaint.color = pal.secondaryContainer
        enterPaint.color = pal.primary
        scrimPaint.color = pal.scrim
        letterText.color = pal.onSurface
        symbolText.color = pal.onSurfaceVariant
        functionText.color = pal.onSurfaceVariant
        iconText.color = pal.onSurfaceVariant
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        applyPalette()
        invalidate()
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
        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), bgPaint)
        val s = state
        for ((rect, key) in keyRects) {
            val isPressed = touches.any { !it.done && it.rect === rect }
            val active = key is Key.Action && isActive(key.special, s)
            // Pressed keys and latched modifiers share the selected look.
            val selected = isPressed || active
            val paint = when {
                selected -> pressedPaint
                key is Key.Action && key.special == Special.ENTER -> enterPaint
                isLetterStyle(key) -> letterPaint
                else -> functionPaint
            }
            canvas.drawRoundRect(rect, radiusPx, radiusPx, paint)
            drawLabel(canvas, rect, key, s, selected)
        }
        if (trackpadActive) {
            // Dim the key caps while the space bar works as a trackpad, like iOS.
            canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), scrimPaint)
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

    private fun drawLabel(canvas: Canvas, rect: RectF, key: Key, s: KeyboardState, selected: Boolean) {
        when (key) {
            is Key.Glyph -> {
                val main = s.language.output(key.base, if (key.base.isLetter()) s.letterShift else s.shift) ?: ""
                // iPad style: symbol on top, main character below. Letters show only the letter.
                val flick = s.language.output(key.base, true)
                val showSymbol = !key.base.isLetter() && flick != null && flick != main && !s.shift
                letterText.color = if (selected) pal.onSecondaryContainer else pal.onSurface
                symbolText.color = if (selected) pal.onSecondaryContainer else pal.onSurfaceVariant
                if (showSymbol) {
                    canvas.drawText(capLabel(flick!!), rect.centerX(), baseline(rect, symbolText, rect.top + rect.height() * 0.3f), symbolText)
                    canvas.drawText(capLabel(main), rect.centerX(), baseline(rect, letterText, rect.top + rect.height() * 0.64f), letterText)
                } else {
                    canvas.drawText(capLabel(main), rect.centerX(), baseline(rect, letterText), letterText)
                    if (s.language != Language.ENGLISH && key.base.isLetter()) {
                        canvas.drawText(key.base.uppercaseChar().toString(), rect.right - Bob.Space.sm.value * density, rect.top + Bob.Space.lg.value * density, symbolText)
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
                val maxW = rect.width() - Bob.Space.md.value * density
                val w = p.measureText(label)
                if (w > maxW && w > 0f) p.textSize = base * (maxW / w)
                p.color = when {
                    selected -> pal.onSecondaryContainer
                    key.special == Special.ENTER -> pal.onPrimary
                    key.special == Special.SPACE -> pal.onSurface
                    else -> pal.onSurfaceVariant
                }
                canvas.drawText(label, rect.centerX(), baseline(rect, p), p)
                p.textSize = base
            }
        }
    }

    private fun keyAt(x: Float, y: Float): Pair<RectF, Key>? {
        var best: Pair<RectF, Key>? = null
        var bestDist = Float.MAX_VALUE
        for (entry in keyRects) {
            val rect = entry.first
            if (y < rect.top - gapPx || y > rect.bottom + gapPx) continue
            val dx = when {
                x < rect.left -> rect.left - x
                x > rect.right -> x - rect.right
                else -> 0f
            }
            if (dx < bestDist) {
                bestDist = dx
                best = entry
            }
        }
        return if (bestDist <= gapPx * 2) best else null
    }

    private fun isRepeatable(key: Key) = key is Key.Action && key.special in setOf(
        Special.BACKSPACE, Special.LEFT, Special.RIGHT, Special.UP, Special.DOWN,
    )

    private fun isSpace(key: Key) = key is Key.Action && key.special == Special.SPACE

    private fun touch(id: Int): Touch? = touches.firstOrNull { it.id == id }

    /**
     * Repeats a held key: slow at first, then faster. Backspace switches to
     * whole words after a moment. The repeat belongs to its touch and stops
     * only when that finger lifts.
     */
    private fun startRepeat(t: Touch) {
        val start = SystemClock.uptimeMillis()
        val backspace = t.key is Key.Action && t.key.special == Special.BACKSPACE
        val tick = object : Runnable {
            override fun run() {
                if (t !in touches) return
                val held = SystemClock.uptimeMillis() - start
                if (backspace && held >= REPEAT_WORDS_AFTER_MS) {
                    listener?.onDeleteWord()
                    repeatHandler.postDelayed(this, REPEAT_WORD_MS)
                } else {
                    listener?.onKey(t.key)
                    // Ease from the slow interval to the fast one over the first second.
                    val f = ((held - REPEAT_DELAY_MS).toFloat() / 1000f).coerceIn(0f, 1f)
                    repeatHandler.postDelayed(this, (REPEAT_SLOW_MS + (REPEAT_FAST_MS - REPEAT_SLOW_MS) * f).toLong())
                }
            }
        }
        t.repeat = tick
        repeatHandler.postDelayed(tick, REPEAT_DELAY_MS)
    }

    // ------------------------------------------------------ long-press popup

    private fun alternatesFor(key: Key): List<String> {
        if (key !is Key.Glyph || state.ctrl || state.alt) return emptyList()
        val shifted = if (key.base.isLetter()) state.letterShift else state.shift
        return state.language.alternates(key.base, shifted)
    }

    private fun armLongPress(t: Touch) {
        val alts = alternatesFor(t.key)
        if (alts.isEmpty() || popupHost == null) return
        val open = Runnable {
            t.longPress = null
            // A flick down that started before the hold time ran out wins.
            if (t in touches && !t.done && !t.flicked) openPopup(t, alts)
        }
        t.longPress = open
        repeatHandler.postDelayed(open, LONG_PRESS_MS)
    }

    private fun openPopup(t: Touch, alts: List<String>) {
        val host = popupHost ?: return
        // Only one popup at a time.
        touches.forEach { if (it !== t && it.alternates != null) commit(it) }
        val mine = IntArray(2)
        val theirs = IntArray(2)
        getLocationInWindow(mine)
        host.getLocationInWindow(theirs)
        val offX = (mine[0] - theirs[0]).toFloat()
        val offY = (mine[1] - theirs[1]).toFloat()
        val w = alts.size * popupCellPx + popupPadPx * 2
        val h = popupCellPx + popupPadPx * 2
        // Centred on the key, kept inside the screen edges and below the top of the window.
        val maxLeft = (host.width - padPx - w).coerceAtLeast(padPx)
        val left = (t.rect.centerX() + offX - w / 2).coerceIn(padPx, maxLeft)
        val top = (t.rect.top + offY - popupPadPx - h).coerceAtLeast(0f)
        t.alternates = alts
        t.choice = -1
        t.popupLeft = left - offX + popupPadPx
        host.show(alts.map { capLabel(it) }, RectF(left, top, left + w, top + h), popupCellPx, popupPadPx)
        if (hapticsEnabled) performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
    }

    /** The finger slid: pick the alternate above it. Nothing is picked until it has really moved. */
    private fun updateChoice(t: Touch) {
        val alts = t.alternates ?: return
        if (t.choice < 0 && hypot(t.x - t.downX, t.y - t.downY) < slopPx) return
        val i = ((t.x - t.popupLeft) / popupCellPx).toInt().coerceIn(0, alts.size - 1)
        if (i != t.choice) {
            t.choice = i
            popupHost?.select(i)
        }
    }

    // -------------------------------------------------------------- touches

    /** Types what this touch stands for right now and marks it finished. */
    private fun commit(t: Touch) {
        t.done = true
        t.longPress?.let { repeatHandler.removeCallbacks(it) }
        t.longPress = null
        val alts = t.alternates
        if (alts != null) {
            t.alternates = null
            popupHost?.hide()
            // Released without sliding onto an alternate: the plain key.
            if (t.choice in alts.indices) listener?.onText(alts[t.choice]) else listener?.onKey(t.key)
        } else if (t.key is Key.Glyph && t.y - t.downY > flickPx) {
            listener?.onKeyFlick(t.key)
        } else {
            listener?.onKey(t.key)
        }
    }

    /**
     * Another finger is landing: type every key that is still held, oldest first,
     * so characters come out in the order fingers went down however they lift.
     */
    private fun commitHeld() {
        for (t in ArrayList(touches)) {
            if (t.done || isRepeatable(t.key)) continue
            if (t.id == trackpadPointer) {
                // A space bar already working as a trackpad stays a trackpad.
                if (trackpadActive) continue
                repeatHandler.removeCallbacks(startTrackpad)
                trackpadPointer = -1
            }
            commit(t)
        }
    }

    private fun release(t: Touch) {
        touches.remove(t)
        t.repeat?.let { repeatHandler.removeCallbacks(it) }
        t.longPress?.let { repeatHandler.removeCallbacks(it) }
        if (t.alternates != null) {
            t.alternates = null
            popupHost?.hide()
        }
    }

    /** Drops every touch without typing anything. */
    private fun cancelTouches() {
        repeatHandler.removeCallbacksAndMessages(null)
        touches.clear()
        trackpadPointer = -1
        trackpadActive = false
        popupHost?.hide()
        invalidate()
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        val index = event.actionIndex
        val id = event.getPointerId(index)
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN -> {
                // A new gesture never inherits touches whose release was lost.
                if (event.actionMasked == MotionEvent.ACTION_DOWN && touches.isNotEmpty()) cancelTouches()
                touch(id)?.let { release(it) }
                val x = event.getX(index)
                val y = event.getY(index)
                val (rect, key) = keyAt(x, y) ?: return true
                commitHeld()
                val t = Touch(id, key, rect, x, y)
                touches += t
                if (hapticsEnabled) performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                when {
                    isRepeatable(key) -> {
                        listener?.onKey(key)
                        startRepeat(t)
                    }
                    isSpace(key) -> {
                        trackpadPointer = id
                        trackpadActive = false
                        trackLastX = x
                        trackLastY = y
                        repeatHandler.removeCallbacks(startTrackpad)
                        repeatHandler.postDelayed(startTrackpad, LONG_PRESS_MS)
                    }
                    else -> armLongPress(t)
                }
                invalidate()
            }
            MotionEvent.ACTION_MOVE -> {
                for (i in 0 until event.pointerCount) {
                    val t = touch(event.getPointerId(i)) ?: continue
                    t.x = event.getX(i)
                    t.y = event.getY(i)
                    if (t.done) continue
                    if (t.alternates != null) {
                        updateChoice(t)
                    } else if (!t.flicked && t.y - t.downY > flickPx) {
                        t.flicked = true
                        t.longPress?.let { repeatHandler.removeCallbacks(it) }
                        t.longPress = null
                    }
                    if (t.id == trackpadPointer) {
                        if (!trackpadActive && abs(t.x - t.downX) > trackStepX * 1.5f) {
                            // Dragging the space bar right away also starts the trackpad.
                            repeatHandler.removeCallbacks(startTrackpad)
                            startTrackpad.run()
                        }
                        if (trackpadActive) {
                            val stepsX = ((t.x - trackLastX) / trackStepX).toInt()
                            val stepsY = ((t.y - trackLastY) / trackStepY).toInt()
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
                val t = touch(id)
                val wasTrackpad = id == trackpadPointer && trackpadActive
                if (id == trackpadPointer) {
                    repeatHandler.removeCallbacks(startTrackpad)
                    trackpadPointer = -1
                    trackpadActive = false
                }
                if (t != null) {
                    t.x = event.getX(index)
                    t.y = event.getY(index)
                    if (!t.done && !isRepeatable(t.key) && !wasTrackpad) commit(t)
                    // Only this finger's repeat and timers stop; a held backspace elsewhere keeps going.
                    release(t)
                }
                invalidate()
            }
            MotionEvent.ACTION_CANCEL -> cancelTouches()
        }
        return true
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        cancelTouches()
    }

    override fun onVisibilityChanged(changedView: View, visibility: Int) {
        super.onVisibilityChanged(changedView, visibility)
        if (visibility != VISIBLE) cancelTouches()
    }

    private companion object {
        const val LONG_PRESS_MS = 350L
        const val REPEAT_DELAY_MS = 380L
        const val REPEAT_SLOW_MS = 70f
        const val REPEAT_FAST_MS = 30f
        const val REPEAT_WORDS_AFTER_MS = 1500L
        const val REPEAT_WORD_MS = 170L
    }
}

/**
 * Draws the long-press alternates. It covers the whole keyboard window (shortcut
 * bar included) so a popup for the top row has room above the keys, and it never
 * takes touches: the finger stays with the key that opened it.
 */
class KeyPopupView(context: Context) : View(context) {
    private val density = resources.displayMetrics.density
    private val plate = RectF()
    private val cellRect = RectF()
    private var labels: List<String> = emptyList()
    private var selected = -1
    private var cell = 0f
    private var pad = 0f

    private val platePaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val outlinePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = Bob.Size.stroke.value * density
    }
    private val selectedPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        textSize = Bob.Type.TITLE * density
    }
    private var textColor = 0
    private var selectedTextColor = 0

    init {
        applyPalette()
    }

    /**
     * This layer only overlays the keyboard, it must never size it. Asked how tall
     * it wants to be, it says zero; the parent then gives it the keyboard's exact
     * height. Without this it claims the whole screen and the keys jump to the top.
     */
    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val h = if (MeasureSpec.getMode(heightMeasureSpec) == MeasureSpec.EXACTLY) MeasureSpec.getSize(heightMeasureSpec) else 0
        setMeasuredDimension(MeasureSpec.getSize(widthMeasureSpec), h)
    }

    private fun applyPalette() {
        val pal = BobTheme.palette(context)
        platePaint.color = pal.surfaceContainerHighest
        outlinePaint.color = pal.outlineVariant
        selectedPaint.color = pal.primary
        textColor = pal.onSurface
        selectedTextColor = pal.onPrimary
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        applyPalette()
        invalidate()
    }

    /** Shows one row of alternates on [bounds] (in this view's coordinates), nothing selected yet. */
    fun show(labels: List<String>, bounds: RectF, cell: Float, pad: Float) {
        this.labels = labels
        this.cell = cell
        this.pad = pad
        plate.set(bounds)
        selected = -1
        invalidate()
    }

    fun select(index: Int) {
        if (index == selected) return
        selected = index
        invalidate()
    }

    fun hide() {
        if (labels.isEmpty()) return
        labels = emptyList()
        selected = -1
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        if (labels.isEmpty()) return
        val r = Bob.Radius.MD * density
        canvas.drawRoundRect(plate, r, r, platePaint)
        canvas.drawRoundRect(plate, r, r, outlinePaint)
        val small = Bob.Radius.SM * density
        labels.forEachIndexed { i, label ->
            val left = plate.left + pad + i * cell
            cellRect.set(left, plate.top + pad, left + cell, plate.bottom - pad)
            if (i == selected) canvas.drawRoundRect(cellRect, small, small, selectedPaint)
            textPaint.color = if (i == selected) selectedTextColor else textColor
            // Wide alternates (the Arabic lam-alef pairs) shrink to fit their cell.
            val base = textPaint.textSize
            val w = textPaint.measureText(label)
            if (w > cell - pad && w > 0f) textPaint.textSize = base * ((cell - pad) / w)
            canvas.drawText(label, cellRect.centerX(), cellRect.centerY() - (textPaint.descent() + textPaint.ascent()) / 2, textPaint)
            textPaint.textSize = base
        }
    }
}
