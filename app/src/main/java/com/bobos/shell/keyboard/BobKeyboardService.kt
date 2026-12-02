package com.bobos.shell.keyboard

import android.content.Context
import android.content.res.Configuration
import android.inputmethodservice.InputMethodService
import android.os.SystemClock
import android.text.InputType
import android.view.Gravity
import android.view.KeyCharacterMap
import android.view.KeyEvent
import android.view.View
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast

/**
 * Bob Keyboard.
 *
 * One language state is shared by the on-screen keyboard and the physical
 * Smart Magnetic Keyboard. While Bob Keyboard is the active input method,
 * physical key presses pass through [onKeyDown] first, so Bob Keyboard can
 * type the selected language on the physical keys too and switch language
 * with Ctrl+Space or Alt+Shift, like a PC.
 *
 * For best results, leave Huawei's physical keyboard layout on English (US).
 */
class BobKeyboardService : InputMethodService(), KeyboardView.Listener {

    private var state = KeyboardState()
    private var keyboardView: KeyboardView? = null
    private var stripLanguage: TextView? = null
    private var lastShiftTap = 0L
    private val consumedHardKeys = HashSet<Int>()
    private val prefs by lazy { getSharedPreferences(KeyboardPrefs.FILE, Context.MODE_PRIVATE) }

    override fun onCreate() {
        super.onCreate()
        state = state.copy(language = Language.fromTag(prefs.getString(KeyboardPrefs.LANGUAGE, null)))
    }

    // ---------------------------------------------------------------- views

    override fun onCreateInputView(): View {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(0xFF0E1116.toInt())
        }
        root.addView(buildShortcutStrip())
        keyboardView = KeyboardView(this).also {
            it.listener = this
            it.state = state
            root.addView(it)
        }
        return root
    }

    /** Shown instead of the full keyboard while the physical keyboard is attached. */
    override fun onCreateCandidatesView(): View = buildShortcutStrip()

    override fun onEvaluateInputViewShown(): Boolean {
        val shown = super.onEvaluateInputViewShown()
        setCandidatesViewShown(!shown && hardKeyboardAttached())
        return shown
    }

    private fun hardKeyboardAttached(): Boolean {
        val c = resources.configuration
        return c.keyboard != Configuration.KEYBOARD_NOKEYS &&
            c.hardKeyboardHidden == Configuration.HARDKEYBOARDHIDDEN_NO
    }

    private fun buildShortcutStrip(): View {
        val d = resources.displayMetrics.density
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding((6 * d).toInt(), (4 * d).toInt(), (6 * d).toInt(), 0)
        }
        fun chip(label: String, action: () -> Unit): TextView = TextView(this).apply {
            text = label
            textSize = 14f
            setTextColor(0xFFE8ECF2.toInt())
            setBackgroundColor(0xFF1E232B.toInt())
            setPadding((14 * d).toInt(), (8 * d).toInt(), (14 * d).toInt(), (8 * d).toInt())
            setOnClickListener { action() }
            val lp = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            )
            lp.marginEnd = (6 * d).toInt()
            layoutParams = lp
        }
        val lang = chip(languageChipText()) { toggleLanguage() }
        stripLanguage = lang
        row.addView(lang)
        row.addView(chip("Undo") { sendChord(KeyEvent.KEYCODE_Z, CTRL) })
        row.addView(chip("Redo") { sendChord(KeyEvent.KEYCODE_Z, CTRL or SHIFT) })
        row.addView(chip("Cut") { currentInputConnection?.performContextMenuAction(android.R.id.cut) })
        row.addView(chip("Copy") { currentInputConnection?.performContextMenuAction(android.R.id.copy) })
        row.addView(chip("Paste") { currentInputConnection?.performContextMenuAction(android.R.id.paste) })
        row.addView(chip("Select all") { currentInputConnection?.performContextMenuAction(android.R.id.selectAll) })
        row.addView(chip("Home") { sendChord(KeyEvent.KEYCODE_MOVE_HOME, 0) })
        row.addView(chip("End") { sendChord(KeyEvent.KEYCODE_MOVE_END, 0) })
        row.addView(chip("Keyboards") { showPicker() })
        return HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            addView(row)
        }
    }

    private fun languageChipText() = "🌐 ${state.language.displayName}"

    private fun showPicker() {
        (getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager).showInputMethodPicker()
    }

    private fun render() {
        keyboardView?.state = state
        stripLanguage?.text = languageChipText()
    }

    // ------------------------------------------------------------ on-screen

    override fun onKey(key: Key) {
        when (key) {
            is Key.Glyph -> typeGlyph(key.base)
            is Key.Action -> onAction(key.special)
        }
    }

    private fun typeGlyph(base: Char) {
        val ic = currentInputConnection ?: return
        if (state.ctrl || state.alt) {
            // Ctrl/Alt chords go to the app as real key events, like a physical keyboard.
            val code = keyCodeFor(base)
            if (code != KeyEvent.KEYCODE_UNKNOWN) {
                var meta = 0
                if (state.ctrl) meta = meta or CTRL
                if (state.alt) meta = meta or ALT
                if (state.shift) meta = meta or SHIFT
                sendChord(code, meta)
            }
            state = state.copy(ctrl = false, alt = false, shift = false)
            render()
            return
        }
        val shifted = if (base.isLetter()) state.letterShift else state.shift
        state.language.output(base, shifted)?.let { ic.commitText(it, 1) }
        if (state.shift) {
            state = state.copy(shift = false)
            render()
        }
    }

    private fun onAction(special: Special) {
        val ic = currentInputConnection
        val nav = (if (state.shift) SHIFT else 0) or (if (state.ctrl) CTRL else 0)
        when (special) {
            Special.SHIFT -> {
                val now = SystemClock.uptimeMillis()
                state = if (now - lastShiftTap < 300) {
                    state.copy(capsLock = !state.capsLock, shift = false)
                } else {
                    state.copy(shift = !state.shift)
                }
                lastShiftTap = now
            }
            Special.CAPS -> state = state.copy(capsLock = !state.capsLock)
            Special.CTRL -> state = state.copy(ctrl = !state.ctrl)
            Special.ALT -> state = state.copy(alt = !state.alt)
            Special.LANG -> toggleLanguage()
            Special.SPACE -> {
                if (state.ctrl) toggleLanguage() else ic?.commitText(" ", 1)
                state = state.copy(ctrl = false)
            }
            Special.BACKSPACE -> sendChord(KeyEvent.KEYCODE_DEL, if (state.ctrl) CTRL else 0)
            Special.ENTER -> enter()
            Special.TAB -> sendChord(KeyEvent.KEYCODE_TAB, if (state.shift) SHIFT else 0)
            Special.ESC -> sendChord(KeyEvent.KEYCODE_ESCAPE, 0)
            Special.LEFT -> sendChord(KeyEvent.KEYCODE_DPAD_LEFT, nav)
            Special.RIGHT -> sendChord(KeyEvent.KEYCODE_DPAD_RIGHT, nav)
            Special.UP -> sendChord(KeyEvent.KEYCODE_DPAD_UP, nav)
            Special.DOWN -> sendChord(KeyEvent.KEYCODE_DPAD_DOWN, nav)
            Special.HIDE -> requestHideSelf(0)
        }
        render()
    }

    private fun enter() {
        val ic = currentInputConnection ?: return
        val info = currentInputEditorInfo
        val action = info?.imeOptions?.and(EditorInfo.IME_MASK_ACTION) ?: EditorInfo.IME_ACTION_NONE
        val multiLine = info != null && (info.inputType and InputType.TYPE_TEXT_FLAG_MULTI_LINE) != 0
        val noEnterAction = info != null && (info.imeOptions and EditorInfo.IME_FLAG_NO_ENTER_ACTION) != 0
        if (!multiLine && !noEnterAction &&
            action != EditorInfo.IME_ACTION_NONE && action != EditorInfo.IME_ACTION_UNSPECIFIED
        ) {
            ic.performEditorAction(action)
        } else {
            sendChord(KeyEvent.KEYCODE_ENTER, 0)
        }
    }

    private fun sendChord(keyCode: Int, meta: Int) {
        val ic = currentInputConnection ?: return
        val now = SystemClock.uptimeMillis()
        val flags = KeyEvent.FLAG_SOFT_KEYBOARD or KeyEvent.FLAG_KEEP_TOUCH_MODE
        ic.sendKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_DOWN, keyCode, 0, meta, KeyCharacterMap.VIRTUAL_KEYBOARD, 0, flags))
        ic.sendKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_UP, keyCode, 0, meta, KeyCharacterMap.VIRTUAL_KEYBOARD, 0, flags))
    }

    private fun keyCodeFor(base: Char): Int {
        val events = KeyCharacterMap.load(KeyCharacterMap.VIRTUAL_KEYBOARD).getEvents(charArrayOf(base.lowercaseChar()))
        return events?.firstOrNull { it.action == KeyEvent.ACTION_DOWN && !KeyEvent.isModifierKey(it.keyCode) }?.keyCode
            ?: KeyEvent.KEYCODE_UNKNOWN
    }

    private fun toggleLanguage() {
        state = state.copy(language = state.language.next())
        prefs.edit().putString(KeyboardPrefs.LANGUAGE, state.language.tag).apply()
        render()
        if (keyboardView?.isShown != true) {
            Toast.makeText(this, state.language.displayName, Toast.LENGTH_SHORT).show()
        }
    }

    // ------------------------------------------------------------- physical

    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        if (currentInputConnection == null || event.isSoftKeyboard()) return super.onKeyDown(keyCode, event)

        // Language switch: Ctrl+Space, Logo(Meta)+Space, or Alt+Shift.
        if (keyCode == KeyEvent.KEYCODE_SPACE && (event.isCtrlPressed || event.isMetaPressed)) {
            if (event.repeatCount == 0) toggleLanguage()
            consumedHardKeys += keyCode
            return true
        }
        val shiftKey = keyCode == KeyEvent.KEYCODE_SHIFT_LEFT || keyCode == KeyEvent.KEYCODE_SHIFT_RIGHT
        val altKey = keyCode == KeyEvent.KEYCODE_ALT_LEFT || keyCode == KeyEvent.KEYCODE_ALT_RIGHT
        if (event.repeatCount == 0 && ((shiftKey && event.isAltPressed) || (altKey && event.isShiftPressed))) {
            toggleLanguage()
            return super.onKeyDown(keyCode, event)
        }

        // Retype printable keys in the selected language.
        if (!event.isCtrlPressed && !event.isAltPressed && !event.isMetaPressed && state.language != Language.ENGLISH) {
            val base = event.getUnicodeChar(0)
            if (base != 0) {
                val c = base.toChar().lowercaseChar()
                if (state.language.handles(c)) {
                    val out = state.language.output(c, event.isShiftPressed)
                    if (out != null) {
                        currentInputConnection.commitText(out, 1)
                        consumedHardKeys += keyCode
                        return true
                    }
                }
            }
        }
        return super.onKeyDown(keyCode, event)
    }

    override fun onKeyUp(keyCode: Int, event: KeyEvent): Boolean {
        if (consumedHardKeys.remove(keyCode)) return true
        return super.onKeyUp(keyCode, event)
    }

    private fun KeyEvent.isSoftKeyboard() = (flags and KeyEvent.FLAG_SOFT_KEYBOARD) != 0

    override fun onStartInputView(info: EditorInfo?, restarting: Boolean) {
        super.onStartInputView(info, restarting)
        state = state.copy(
            language = Language.fromTag(prefs.getString(KeyboardPrefs.LANGUAGE, null)),
            shift = false, ctrl = false, alt = false,
        )
        render()
    }

    companion object {
        private const val CTRL = KeyEvent.META_CTRL_ON or KeyEvent.META_CTRL_LEFT_ON
        private const val ALT = KeyEvent.META_ALT_ON or KeyEvent.META_ALT_LEFT_ON
        private const val SHIFT = KeyEvent.META_SHIFT_ON or KeyEvent.META_SHIFT_LEFT_ON
    }
}

object KeyboardPrefs {
    const val FILE = "bob_keyboard"
    const val LANGUAGE = "language"
}
