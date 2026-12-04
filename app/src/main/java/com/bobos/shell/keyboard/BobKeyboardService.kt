package com.bobos.shell.keyboard

import android.annotation.SuppressLint
import android.content.Context
import android.content.res.Configuration
import android.inputmethodservice.InputMethodService
import android.os.SystemClock
import android.text.InputType
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.KeyCharacterMap
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import com.bobos.shell.ui.BobGlass
import androidx.compose.ui.unit.dp
import kotlin.math.abs

/**
 * Bob Keyboard: iPad-style on-screen keyboard that shares one language with
 * the physical Smart Magnetic Keyboard.
 *
 * While Bob Keyboard is the active input method, physical key presses pass
 * through [onKeyDown] first, so it can type the selected language on the
 * physical keys and switch language with Ctrl+Space, Logo+Space or Alt+Shift.
 * Leave Huawei's physical keyboard layout on English (US).
 */
class BobKeyboardService : InputMethodService(), KeyboardView.Listener {

    private var state = KeyboardState()
    private var keyboardView: KeyboardView? = null
    private var emojiView: androidx.compose.ui.platform.ComposeView? = null

    /** iOS-style emoji keyboard in place of the keys, same height. */
    private fun showEmoji(show: Boolean) {
        val kv = keyboardView ?: return
        val ev = emojiView ?: return
        if (show) {
            val h = (kv.height / density).dp
            ev.setContent {
                com.bobos.shell.ui.BobTheme { EmojiPanel(
                    height = h,
                    context = this,
                    onEmoji = { currentInputConnection?.commitText(it, 1) },
                    onDelete = { sendChord(KeyEvent.KEYCODE_DEL, 0) },
                    onAbc = { showEmoji(false) },
                ) }
            }
            ev.visibility = View.VISIBLE
            kv.visibility = View.INVISIBLE
        } else {
            ev.visibility = View.GONE
            kv.visibility = View.VISIBLE
        }
    }
    private var lastShiftTap = 0L
    private var lastSpaceAt = 0L
    private var autoShifted = false
    private val consumedHardKeys = HashSet<Int>()
    private val prefs by lazy { getSharedPreferences(KeyboardPrefs.FILE, Context.MODE_PRIVATE) }
    private val density by lazy { resources.displayMetrics.density }
    private var blurOn = false

    /** Lifecycle for Compose inside the keyboard window. */
    private val imeHost = com.bobos.shell.shell.ComposeOverlayHost()

    /**
     * Huawei's magnetic keyboard does not always change the configuration when
     * it is pulled off, so also watch the input device itself.
     */
    private val deviceListener = object : android.hardware.input.InputManager.InputDeviceListener {
        override fun onInputDeviceAdded(deviceId: Int) = onKeyboardMaybeChanged()
        override fun onInputDeviceRemoved(deviceId: Int) = onKeyboardMaybeChanged()
        override fun onInputDeviceChanged(deviceId: Int) = onKeyboardMaybeChanged()
    }

    private fun physicalKeyboardPresent(): Boolean = android.view.InputDevice.getDeviceIds().any { id ->
        val d = android.view.InputDevice.getDevice(id) ?: return@any false
        !d.isVirtual && d.isExternal && d.keyboardType == android.view.InputDevice.KEYBOARD_TYPE_ALPHABETIC && d.isEnabled
    }

    private var keyboardPresent = false

    private fun onKeyboardMaybeChanged() {
        val present = physicalKeyboardPresent()
        if (present == keyboardPresent) return
        keyboardPresent = present
        updateInputViewShown()
        if (!present && currentInputStarted) requestShowSelf(0)
    }

    override fun onCreate() {
        super.onCreate()
        window.window?.decorView?.let { imeHost.attach(it) }
        keyboardPresent = physicalKeyboardPresent()
        getSystemService(android.hardware.input.InputManager::class.java)
            .registerInputDeviceListener(deviceListener, android.os.Handler(mainLooper))
        state = state.copy(language = Language.fromTag(prefs.getString(KeyboardPrefs.LANGUAGE, null)))
    }

    // ---------------------------------------------------------------- views

    override fun onCreateInputView(): View {
        blurOn = runCatching {
            if (BobGlass.crossWindowBlurEnabled(this)) {
                window.window?.setBackgroundBlurRadius((40 * density).toInt())
                true
            } else {
                false
            }
        }.getOrDefault(false)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(com.bobos.shell.ui.BobTheme.palette(this@BobKeyboardService).surfaceContainer)
        }
        root.addView(buildShortcutBar(), LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, (46 * density).toInt()))
        val container = android.widget.FrameLayout(this)
        keyboardView = KeyboardView(this).also {
            it.listener = this
            it.state = state
            it.translucent = blurOn
            it.rows = if (KeyboardPrefs.layout(this) == "pc") PcLayout.rows else IpadLayout.rows
            container.addView(it)
        }
        emojiView = androidx.compose.ui.platform.ComposeView(this).also {
            imeHost.attach(it)
            it.visibility = View.GONE
            container.addView(it)
        }
        root.addView(container)
        return root
    }

    /** Shown instead of the full keyboard while the physical keyboard is attached. */
    override fun onCreateCandidatesView(): View = buildShortcutBar(forCandidates = true).apply {
        setBackgroundColor(com.bobos.shell.ui.BobTheme.palette(this@BobKeyboardService).surfaceContainer)
    }

    /** Never take over the whole screen in landscape. */
    override fun onEvaluateFullscreenMode(): Boolean = false

    private var hardWasAttached = false

    /**
     * Magnetic keyboard detached while typing: show the on-screen keyboard
     * right away instead of waiting for the next tap in a text field.
     */
    override fun onConfigurationChanged(newConfig: Configuration) {
        val wasAttached = hardWasAttached
        super.onConfigurationChanged(newConfig)
        val attached = hardKeyboardAttached()
        hardWasAttached = attached
        if (wasAttached && !attached && currentInputStarted) {
            updateInputViewShown()
            requestShowSelf(0)
        } else if (!wasAttached && attached) {
            updateInputViewShown()
        }
    }

    override fun onEvaluateInputViewShown(): Boolean {
        hardWasAttached = hardKeyboardAttached()
        val shown = super.onEvaluateInputViewShown() || !physicalKeyboardPresent()
        setCandidatesViewShown(!shown && hardKeyboardAttached())
        return shown
    }

    private fun hardKeyboardAttached(): Boolean {
        val c = resources.configuration
        return c.keyboard != Configuration.KEYBOARD_NOKEYS &&
            c.hardKeyboardHidden == Configuration.HARDKEYBOARDHIDDEN_NO
    }

    private val languageName = androidx.compose.runtime.mutableStateOf(Language.ENGLISH.displayName)

    /** iPad shortcut bar: edit actions left, language center, clipboard right. Real vector icons. */
    /** Autofill chips (NordPass and other password managers) sit over the bar's centre. */
    private var inputStrip: LinearLayout? = null
    private var candidatesStrip: LinearLayout? = null

    private fun buildShortcutBar(forCandidates: Boolean = false): View {
        val frame = android.widget.FrameLayout(this)
        frame.addView(buildComposeBar())
        val strip = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            setBackgroundColor(com.bobos.shell.ui.BobTheme.palette(this@BobKeyboardService).surfaceContainer)
            visibility = View.GONE
        }
        val scroller = android.widget.HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            addView(strip)
        }
        frame.addView(
            scroller,
            android.widget.FrameLayout.LayoutParams(
                android.widget.FrameLayout.LayoutParams.WRAP_CONTENT,
                android.widget.FrameLayout.LayoutParams.MATCH_PARENT,
                Gravity.CENTER,
            ),
        )
        if (forCandidates) candidatesStrip = strip else inputStrip = strip
        return frame
    }

    private fun buildComposeBar(): View {
        val view = androidx.compose.ui.platform.ComposeView(this)
        imeHost.attach(view)
        view.setContent { com.bobos.shell.ui.BobTheme {
            ShortcutBar(
                language = languageName.value,
                onUndo = { sendChord(KeyEvent.KEYCODE_Z, CTRL) },
                onRedo = { sendChord(KeyEvent.KEYCODE_Z, CTRL or SHIFT) },
                onPaste = { currentInputConnection?.performContextMenuAction(android.R.id.paste) },
                onLanguage = { toggleLanguage() },
                onCut = { currentInputConnection?.performContextMenuAction(android.R.id.cut) },
                onCopy = { currentInputConnection?.performContextMenuAction(android.R.id.copy) },
                onSelectAll = { currentInputConnection?.performContextMenuAction(android.R.id.selectAll) },
                onSwitchKeyboard = {
                    (getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager).showInputMethodPicker()
                },
            )
        } }
        return view
    }

    override fun onDestroy() {
        runCatching { getSystemService(android.hardware.input.InputManager::class.java).unregisterInputDeviceListener(deviceListener) }
        imeHost.destroy()
        super.onDestroy()
    }

    private fun render() {
        keyboardView?.state = state
        languageName.value = state.language.displayName
    }

    // ---------------------------------------------------- inline autofill

    /** Ask password managers to show their suggestions inside the keyboard bar. */
    override fun onCreateInlineSuggestionsRequest(uiExtras: android.os.Bundle): android.view.inputmethod.InlineSuggestionsRequest? {
        val chip = androidx.autofill.inline.v1.InlineSuggestionUi.newStyleBuilder()
            .setSingleIconChipStyle(
                androidx.autofill.inline.common.ViewStyle.Builder()
                    .setBackground(android.graphics.drawable.Icon.createWithResource(this, com.bobos.shell.R.drawable.inline_chip_bg))
                    .setPadding(12, 0, 12, 0)
                    .build(),
            )
            .setChipStyle(
                androidx.autofill.inline.common.ViewStyle.Builder()
                    .setBackground(android.graphics.drawable.Icon.createWithResource(this, com.bobos.shell.R.drawable.inline_chip_bg))
                    .setPadding(16, 0, 16, 0)
                    .build(),
            )
            .setTitleStyle(
                androidx.autofill.inline.common.TextViewStyle.Builder()
                    .setTextColor(android.graphics.Color.WHITE)
                    .setTextSize(15f)
                    .build(),
            )
            .setSubtitleStyle(
                androidx.autofill.inline.common.TextViewStyle.Builder()
                    .setTextColor(0x99FFFFFF.toInt())
                    .setTextSize(13f)
                    .build(),
            )
            .build()
        val styles = androidx.autofill.inline.UiVersions.newStylesBuilder().addStyle(chip).build()
        val min = android.util.Size((80 * density).toInt(), (34 * density).toInt())
        val max = android.util.Size((420 * density).toInt(), (38 * density).toInt())
        val spec = android.widget.inline.InlinePresentationSpec.Builder(min, max).setStyle(styles).build()
        return android.view.inputmethod.InlineSuggestionsRequest.Builder(listOf(spec))
            .setMaxSuggestionCount(6)
            .build()
    }

    /** Show the chips; tapping one fills the field (the password manager does the filling). */
    override fun onInlineSuggestionsResponse(response: android.view.inputmethod.InlineSuggestionsResponse): Boolean {
        val strip = (if (keyboardView?.isShown == true) inputStrip else candidatesStrip ?: inputStrip) ?: return false
        strip.removeAllViews()
        val suggestions = response.inlineSuggestions
        strip.visibility = if (suggestions.isEmpty()) View.GONE else View.VISIBLE
        val size = android.util.Size(android.view.ViewGroup.LayoutParams.WRAP_CONTENT, (38 * density).toInt())
        suggestions.forEach { suggestion ->
            runCatching {
                suggestion.inflate(this, size, mainExecutor) { view ->
                    if (view != null) {
                        strip.addView(
                            view,
                            LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                                marginEnd = (8 * density).toInt()
                            },
                        )
                    }
                }
            }
        }
        if (suggestions.isNotEmpty() && !isInputViewShown) setCandidatesViewShown(true)
        return true
    }

    override fun onFinishInputView(finishingInput: Boolean) {
        super.onFinishInputView(finishingInput)
        inputStrip?.let { it.removeAllViews(); it.visibility = View.GONE }
        candidatesStrip?.let { it.removeAllViews(); it.visibility = View.GONE }
    }

    // ------------------------------------------------------------ on-screen

    override fun onKey(key: Key) {
        when (key) {
            is Key.Glyph -> typeGlyph(key.base, flick = false)
            is Key.Action -> onAction(key.special)
        }
    }

    override fun onKeyFlick(key: Key.Glyph) = typeGlyph(key.base, flick = true)

    override fun onCursor(dx: Int, dy: Int) {
        repeat(abs(dx)) { sendChord(if (dx > 0) KeyEvent.KEYCODE_DPAD_RIGHT else KeyEvent.KEYCODE_DPAD_LEFT, 0) }
        repeat(abs(dy)) { sendChord(if (dy > 0) KeyEvent.KEYCODE_DPAD_DOWN else KeyEvent.KEYCODE_DPAD_UP, 0) }
    }

    private fun typeGlyph(base: Char, flick: Boolean) {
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
        val shifted = when {
            flick -> true
            base.isLetter() -> state.letterShift
            else -> state.shift
        }
        state.language.output(base, shifted)?.let { ic.commitText(it, 1) }
        lastSpaceAt = 0L
        if (state.shift) {
            state = state.copy(shift = false)
            autoShifted = false
        }
        updateAutoShift()
        render()
    }

    private fun onAction(special: Special) {
        val nav = (if (state.shift) SHIFT else 0) or (if (state.ctrl) CTRL else 0)
        when (special) {
            Special.SHIFT -> {
                val now = SystemClock.uptimeMillis()
                state = if (now - lastShiftTap < 300) {
                    state.copy(capsLock = !state.capsLock, shift = false)
                } else {
                    state.copy(shift = !state.shift)
                }
                autoShifted = false
                lastShiftTap = now
            }
            Special.CAPS -> state = state.copy(capsLock = !state.capsLock)
            Special.CTRL -> state = state.copy(ctrl = !state.ctrl)
            Special.ALT -> state = state.copy(alt = !state.alt)
            Special.LANG -> toggleLanguage()
            Special.SPACE -> {
                if (state.ctrl) {
                    toggleLanguage()
                    state = state.copy(ctrl = false)
                } else {
                    typeSpace()
                }
            }
            Special.BACKSPACE -> {
                sendChord(KeyEvent.KEYCODE_DEL, if (state.ctrl) CTRL else 0)
                lastSpaceAt = 0L
                updateAutoShift()
            }
            Special.ENTER -> {
                enter()
                updateAutoShift()
            }
            Special.TAB -> sendChord(KeyEvent.KEYCODE_TAB, if (state.shift) SHIFT else 0)
            Special.ESC -> sendChord(KeyEvent.KEYCODE_ESCAPE, 0)
            Special.LEFT -> sendChord(KeyEvent.KEYCODE_DPAD_LEFT, nav)
            Special.RIGHT -> sendChord(KeyEvent.KEYCODE_DPAD_RIGHT, nav)
            Special.UP -> sendChord(KeyEvent.KEYCODE_DPAD_UP, nav)
            Special.DOWN -> sendChord(KeyEvent.KEYCODE_DPAD_DOWN, nav)
            Special.HIDE -> requestHideSelf(0)
            Special.EMOJI -> showEmoji(true)
        }
        render()
    }

    /** iOS: double-tap space types ". " after a word. */
    private fun typeSpace() {
        val ic = currentInputConnection ?: return
        val now = SystemClock.uptimeMillis()
        val before = ic.getTextBeforeCursor(2, 0)?.toString().orEmpty()
        if (KeyboardPrefs.flag(this, "double_space") && now - lastSpaceAt < 450 && before.length == 2 && before[1] == ' ' && before[0].isLetterOrDigit() && isPlainText()) {
            ic.deleteSurroundingText(1, 0)
            ic.commitText(". ", 1)
            lastSpaceAt = 0L
        } else {
            ic.commitText(" ", 1)
            lastSpaceAt = now
        }
        updateAutoShift()
    }

    private fun isPlainText(): Boolean {
        val type = currentInputEditorInfo?.inputType ?: return false
        if (type and InputType.TYPE_MASK_CLASS != InputType.TYPE_CLASS_TEXT) return false
        val variation = type and InputType.TYPE_MASK_VARIATION
        return variation != InputType.TYPE_TEXT_VARIATION_PASSWORD &&
            variation != InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD &&
            variation != InputType.TYPE_TEXT_VARIATION_URI &&
            variation != InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS
    }

    /** iOS auto-capitalization, driven by what the app asks for. */
    private fun updateAutoShift() {
        if (!KeyboardPrefs.flag(this, "autocap")) return
        if (state.capsLock || state.language != Language.ENGLISH) return
        val info = currentInputEditorInfo ?: return
        val ic = currentInputConnection ?: return
        val caps = ic.getCursorCapsMode(info.inputType) != 0
        if (caps && !state.shift) {
            state = state.copy(shift = true)
            autoShifted = true
        } else if (!caps && autoShifted) {
            state = state.copy(shift = false)
            autoShifted = false
        }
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
        val enabled = KeyboardPrefs.languages(this)
        var next = state.language.next()
        repeat(Language.entries.size) { if (next !in enabled) next = next.next() }
        state = state.copy(language = next)
        prefs.edit().putString(KeyboardPrefs.LANGUAGE, state.language.tag).apply()
        if (state.language != Language.ENGLISH && autoShifted) {
            state = state.copy(shift = false)
            autoShifted = false
        }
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
        autoShifted = false
        lastSpaceAt = 0L
        keyboardView?.let { kv ->
            val wanted = if (KeyboardPrefs.layout(this) == "pc") PcLayout.rows else IpadLayout.rows
            if (kv.rows !== wanted) kv.rows = wanted
        }
        showEmoji(false)
        updateAutoShift()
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

    private fun p(c: Context) = c.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    fun languages(c: Context): Set<Language> =
        p(c).getString("languages", null)?.split(",")?.mapNotNull { t -> Language.entries.firstOrNull { it.tag == t } }?.toSet()
            ?.ifEmpty { null } ?: Language.entries.toSet()

    fun setLanguages(c: Context, set: Set<Language>) = p(c).edit().putString("languages", set.joinToString(",") { it.tag }).apply()

    fun layout(c: Context) = p(c).getString("layout", "ipad")!!
    fun setLayout(c: Context, v: String) = p(c).edit().putString("layout", v).apply()

    fun flag(c: Context, key: String, default: Boolean = true) = p(c).getBoolean(key, default)
    fun setFlag(c: Context, key: String, v: Boolean) = p(c).edit().putBoolean(key, v).apply()
}
