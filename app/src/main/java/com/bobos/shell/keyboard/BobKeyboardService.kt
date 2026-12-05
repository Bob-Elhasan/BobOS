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
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import android.view.inputmethod.InputMethodManager
import android.widget.LinearLayout
import android.widget.Toast
import androidx.compose.ui.unit.dp
import com.bobos.shell.ui.Bob
import com.bobos.shell.ui.BobTheme
import java.io.File
import kotlin.math.abs

/**
 * Bob Keyboard: iPad-style on-screen keyboard that shares one language with
 * the physical Smart Magnetic Keyboard.
 *
 * While Bob Keyboard is the active input method, physical key presses pass
 * through [onKeyDown] first, so it can type the selected language on the
 * physical keys and switch language with Ctrl+Space, Logo+Space or Alt+Shift.
 * Leave Huawei's physical keyboard layout on English (US).
 *
 * On-screen typing in ordinary text fields keeps the current word as composing
 * text, offers completions and next words in the shortcut bar, and fixes clear
 * typos on space. [WordComposer] holds that logic and the rules that keep the
 * composing state in step with the editor.
 */
class BobKeyboardService : InputMethodService(), KeyboardView.Listener {

    private var state = KeyboardState()
    private var keyboardView: KeyboardView? = null
    private val words: WordEngine get() = KeyboardWords.get(this)
    private var emojiView: androidx.compose.ui.platform.ComposeView? = null

    /** iOS-style emoji keyboard in place of the keys, same height. */
    private fun showEmoji(show: Boolean) {
        val kv = keyboardView ?: return
        val ev = emojiView ?: return
        if (show) {
            composer.finish()
            val h = (kv.height / density).dp
            ev.setContent {
                BobTheme { EmojiPanel(
                    height = h,
                    context = this,
                    onEmoji = { composer.insert(it) },
                    onDelete = { composer.backspace(false); render() },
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
    private var autoShifted = false
    private val consumedHardKeys = HashSet<Int>()
    private val prefs by lazy { getSharedPreferences(KeyboardPrefs.FILE, Context.MODE_PRIVATE) }
    private val density by lazy { resources.displayMetrics.density }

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
        if (!present) lastPhysicalKeyAt = 0L
        updateInputViewShown()
        if (!present && currentInputStarted) requestShowSelf(0)
    }

    override fun onCreate() {
        super.onCreate()
        window.window?.decorView?.let { imeHost.attach(it) }
        keyboardPresent = physicalKeyboardPresent()
        // Let the on-screen keys show with the keyboard cover attached, where allowed.
        KeyboardSetup.allowWithCover(this)
        KeyboardWords.get(this)
        getSystemService(android.hardware.input.InputManager::class.java)
            .registerInputDeviceListener(deviceListener, android.os.Handler(mainLooper))
        state = state.copy(language = Language.fromTag(prefs.getString(KeyboardPrefs.LANGUAGE, null)))
    }

    // ---------------------------------------------------------------- views

    override fun onCreateInputView(): View {
        val column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(BobTheme.palette(this@BobKeyboardService).surfaceContainerLow)
        }
        column.addView(buildShortcutBar(), LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, (Bob.Size.touch.value * density).toInt()))
        val container = android.widget.FrameLayout(this)
        // Long-press alternates are drawn on a layer over the bar and the keys, inside
        // this window, so a popup for the top row has the bar's height to open into.
        val popups = KeyPopupView(this)
        keyboardView = KeyboardView(this).also {
            it.listener = this
            it.state = state
            it.rows = if (KeyboardPrefs.layout(this) == "pc") PcLayout.rows else IpadLayout.rows
            it.hapticsEnabled = KeyboardPrefs.flag(this, KeyboardPrefs.HAPTICS)
            it.popupHost = popups
            container.addView(it)
        }
        emojiView = androidx.compose.ui.platform.ComposeView(this).also {
            imeHost.attach(it)
            it.visibility = View.GONE
            container.addView(it)
        }
        column.addView(container)
        val root = android.widget.FrameLayout(this)
        root.addView(column, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        root.addView(popups, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        return root
    }

    /** Shown instead of the full keyboard while the physical keyboard is attached. */
    override fun onCreateCandidatesView(): View = buildShortcutBar(forCandidates = true).apply {
        setBackgroundColor(BobTheme.palette(this@BobKeyboardService).surfaceContainerLow)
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
            lastPhysicalKeyAt = 0L
            updateInputViewShown()
            requestShowSelf(0)
        } else if (!wasAttached && attached) {
            updateInputViewShown()
        }
    }

    /**
     * The on-screen keys show unless you are actually typing on a physical
     * keyboard. Huawei reports the keyboard cover as connected even folded
     * behind the tablet, so "connected" alone can't hide the keys: a real
     * keystroke in the last few minutes does. Detaching the cover resets it.
     */
    override fun onEvaluateInputViewShown(): Boolean {
        hardWasAttached = hardKeyboardAttached()
        val shown = !typingOnHardware()
        setCandidatesViewShown(!shown)
        return shown
    }

    private fun typingOnHardware() = (physicalKeyboardPresent() || hardWasAttached) &&
        android.os.SystemClock.uptimeMillis() - lastPhysicalKeyAt < PHYSICAL_TYPING_MS

    /**
     * Tapping a text field asks for the keyboard "implicitly", and Android's own
     * check refuses implicit requests whenever any physical keyboard is reported,
     * which on Huawei means always (the cover). Show anyway, unless you are
     * actually typing on a physical keyboard.
     */
    override fun onShowInputRequested(flags: Int, configChange: Boolean): Boolean {
        if (typingOnHardware()) return super.onShowInputRequested(flags, configChange)
        return true
    }

    /** When a physical key last typed something; 0 = not since the keyboard was attached. */
    private var lastPhysicalKeyAt = 0L

    private fun notePhysicalKey(event: KeyEvent) {
        if (KeyEvent.isModifierKey(event.keyCode)) return
        val dev = event.device ?: return
        if (dev.isVirtual) return
        // Only real typing counts: volume, pen buttons and the like come from
        // non-virtual devices too, and must not hide the on-screen keys.
        if (dev.keyboardType != android.view.InputDevice.KEYBOARD_TYPE_ALPHABETIC) return
        if (!event.isPrintingKey && event.keyCode !in TYPING_KEYS) return
        val first = android.os.SystemClock.uptimeMillis() - lastPhysicalKeyAt >= PHYSICAL_TYPING_MS
        lastPhysicalKeyAt = android.os.SystemClock.uptimeMillis()
        // First keystroke: tuck the on-screen keys away, keep the bar.
        if (first && isInputViewShown) updateInputViewShown()
    }

    private fun hardKeyboardAttached(): Boolean {
        val c = resources.configuration
        return c.keyboard != Configuration.KEYBOARD_NOKEYS &&
            c.hardKeyboardHidden == Configuration.HARDKEYBOARDHIDDEN_NO
    }

    private val languageName = androidx.compose.runtime.mutableStateOf(Language.ENGLISH.displayName)

    /** Word suggestions for the bar: empty, or exactly three slots (left, middle, right). */
    private val strip = androidx.compose.runtime.mutableStateOf<List<StripItem?>>(emptyList())

    /** True while password manager chips cover the centre of the bar. */
    private val chipsShown = androidx.compose.runtime.mutableStateOf(false)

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
            setBackgroundColor(BobTheme.palette(this@BobKeyboardService).surfaceContainerLow)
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
        view.setContent { BobTheme {
            ShortcutBar(
                language = languageName.value,
                suggestions = strip.value,
                showCentre = !chipsShown.value,
                onSuggestion = { pickSuggestion(it) },
                onUndo = { outsideAction { sendChord(KeyEvent.KEYCODE_Z, CTRL) } },
                onRedo = { outsideAction { sendChord(KeyEvent.KEYCODE_Z, CTRL or SHIFT) } },
                onPaste = { outsideAction { currentInputConnection?.performContextMenuAction(android.R.id.paste) } },
                onLanguage = { toggleLanguage() },
                onCut = { outsideAction { currentInputConnection?.performContextMenuAction(android.R.id.cut) } },
                onCopy = { outsideAction { currentInputConnection?.performContextMenuAction(android.R.id.copy) } },
                onSelectAll = { outsideAction { currentInputConnection?.performContextMenuAction(android.R.id.selectAll) } },
                onSwitchKeyboard = {
                    if (!isInputViewShown) {
                        // Only the bar is up (physical typing): bring the keys back.
                        lastPhysicalKeyAt = 0L
                        updateInputViewShown()
                    } else {
                        (getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager).showInputMethodPicker()
                    }
                },
            )
        } }
        return view
    }

    override fun onDestroy() {
        runCatching { getSystemService(android.hardware.input.InputManager::class.java).unregisterInputDeviceListener(deviceListener) }
        imeHost.destroy()
        runCatching { words.flush() }
        super.onDestroy()
    }

    private fun render() {
        keyboardView?.state = state
        languageName.value = state.language.displayName
    }

    // ---------------------------------------------------- inline autofill

    /** Ask password managers to show their suggestions inside the keyboard bar. */
    override fun onCreateInlineSuggestionsRequest(uiExtras: android.os.Bundle): android.view.inputmethod.InlineSuggestionsRequest? {
        val pal = BobTheme.palette(this)
        // The chip shape comes from the drawable; its color follows the theme like a letter key.
        fun chipBackground() = android.graphics.drawable.Icon
            .createWithResource(this, com.bobos.shell.R.drawable.inline_chip_bg)
            .setTint(pal.surfaceContainerHighest)
        val chip = androidx.autofill.inline.v1.InlineSuggestionUi.newStyleBuilder()
            .setSingleIconChipStyle(
                androidx.autofill.inline.common.ViewStyle.Builder()
                    .setBackground(chipBackground())
                    .setPadding(12, 0, 12, 0)
                    .build(),
            )
            .setChipStyle(
                androidx.autofill.inline.common.ViewStyle.Builder()
                    .setBackground(chipBackground())
                    .setPadding(16, 0, 16, 0)
                    .build(),
            )
            .setTitleStyle(
                androidx.autofill.inline.common.TextViewStyle.Builder()
                    .setTextColor(pal.onSurface)
                    .setTextSize(Bob.Type.BODY)
                    .build(),
            )
            .setSubtitleStyle(
                androidx.autofill.inline.common.TextViewStyle.Builder()
                    .setTextColor(pal.onSurfaceVariant)
                    .setTextSize(Bob.Type.BODY_SMALL)
                    .build(),
            )
            .build()
        val styles = androidx.autofill.inline.UiVersions.newStylesBuilder().addStyle(chip).build()
        val min = android.util.Size((80 * density).toInt(), (Bob.Space.xxl.value * density).toInt())
        val max = android.util.Size((420 * density).toInt(), (CHIP_HEIGHT_DP * density).toInt())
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
        // The chips take over the centre of the bar; word suggestions come back when they go.
        chipsShown.value = suggestions.isNotEmpty()
        val size = android.util.Size(android.view.ViewGroup.LayoutParams.WRAP_CONTENT, (CHIP_HEIGHT_DP * density).toInt())
        suggestions.forEach { suggestion ->
            runCatching {
                suggestion.inflate(this, size, mainExecutor) { view ->
                    if (view != null) {
                        strip.addView(
                            view,
                            LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                                marginEnd = (Bob.Space.sm.value * density).toInt()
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
        // The keyboard is going away: the word in progress stays in the text as it is.
        composer.finish()
        composer.breakFlow()
        inputStrip?.let { it.removeAllViews(); it.visibility = View.GONE }
        candidatesStrip?.let { it.removeAllViews(); it.visibility = View.GONE }
        chipsShown.value = false
    }

    // ------------------------------------------------------------ on-screen

    override fun onKey(key: Key) {
        when (key) {
            is Key.Glyph -> typeGlyph(key.base, flick = false)
            is Key.Action -> onAction(key.special)
        }
    }

    override fun onKeyFlick(key: Key.Glyph) = typeGlyph(key.base, flick = true)

    /** A long-press alternate. */
    override fun onText(text: String) = typeOutput(text)

    /** Backspace held for a while. */
    override fun onDeleteWord() {
        composer.deleteWord()
        updateAutoShift()
        render()
    }

    /** Space bar trackpad. Sideways moves set the cursor directly when its position is known. */
    override fun onCursor(dx: Int, dy: Int) {
        composer.beforeOutsideAction()
        if (dx != 0 && !composer.moveCursorBy(dx)) {
            repeat(abs(dx)) { sendChord(if (dx > 0) KeyEvent.KEYCODE_DPAD_RIGHT else KeyEvent.KEYCODE_DPAD_LEFT, 0) }
            composer.selectionUnknown()
        }
        if (dy != 0) {
            repeat(abs(dy)) { sendChord(if (dy > 0) KeyEvent.KEYCODE_DPAD_DOWN else KeyEvent.KEYCODE_DPAD_UP, 0) }
            composer.selectionUnknown()
        }
    }

    private fun typeGlyph(base: Char, flick: Boolean) {
        if (currentInputConnection == null) return
        if (state.ctrl || state.alt) {
            // Ctrl/Alt chords go to the app as real key events, like a physical keyboard.
            val code = keyCodeFor(base)
            if (code != KeyEvent.KEYCODE_UNKNOWN) {
                var meta = 0
                if (state.ctrl) meta = meta or CTRL
                if (state.alt) meta = meta or ALT
                if (state.shift) meta = meta or SHIFT
                outsideAction { sendChord(code, meta) }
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
        val out = state.language.output(base, shifted)
        if (out != null) typeOutput(out) else render()
    }

    /** Types text from a key or a long-press alternate, then lets go of a one-shot Shift. */
    private fun typeOutput(out: String) {
        composer.type(out)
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
                    composer.space(doublePeriod = KeyboardPrefs.flag(this, "double_space") && isPlainText())
                    updateAutoShift()
                }
            }
            Special.BACKSPACE -> {
                composer.backspace(state.ctrl)
                updateAutoShift()
            }
            Special.ENTER -> {
                composer.commitAsTyped()
                enter()
                composer.selectionUnknown()
                updateAutoShift()
            }
            Special.TAB -> outsideAction { sendChord(KeyEvent.KEYCODE_TAB, if (state.shift) SHIFT else 0) }
            Special.ESC -> outsideAction { sendChord(KeyEvent.KEYCODE_ESCAPE, 0) }
            Special.LEFT -> outsideAction { sendChord(KeyEvent.KEYCODE_DPAD_LEFT, nav) }
            Special.RIGHT -> outsideAction { sendChord(KeyEvent.KEYCODE_DPAD_RIGHT, nav) }
            Special.UP -> outsideAction { sendChord(KeyEvent.KEYCODE_DPAD_UP, nav) }
            Special.DOWN -> outsideAction { sendChord(KeyEvent.KEYCODE_DPAD_DOWN, nav) }
            Special.HIDE -> {
                composer.finish()
                requestHideSelf(0)
            }
            Special.EMOJI -> showEmoji(true)
        }
        render()
    }

    /**
     * Something the app does itself (arrow keys, Tab, undo, paste, a Ctrl chord):
     * the word in progress ends first, and afterwards the keyboard no longer
     * assumes where the cursor is until the editor reports it.
     */
    private fun outsideAction(action: () -> Unit) {
        composer.beforeOutsideAction()
        action()
        composer.selectionUnknown()
    }

    // ---------------------------------------------------------------- words

    /** Composing text, suggestions and autocorrect for the on-screen keys. */
    private val composer: WordComposer by lazy {
        WordComposer(
            words,
            object : WordComposer.Host {
                override val connection: InputConnection? get() = currentInputConnection
                override val language: Language get() = state.language
                override fun sendDelete(ctrl: Boolean) = sendChord(KeyEvent.KEYCODE_DEL, if (ctrl) CTRL else 0)
                override fun showSuggestions(items: List<StripItem?>) {
                    if (strip.value != items) strip.value = items
                }
                override fun cursorMoved() {
                    // With the magnetic keyboard attached nothing here is on screen.
                    if (!isInputViewShown) return
                    composer.refreshContext()
                    updateAutoShift()
                    render()
                }
            },
            now = { SystemClock.uptimeMillis() },
        )
    }

    /** A tap on a word in the bar. */
    private fun pickSuggestion(item: StripItem) {
        composer.pick(item)
        if (state.shift) {
            state = state.copy(shift = false)
            autoShifted = false
        }
        updateAutoShift()
        render()
    }

    override fun onUpdateSelection(oldSelStart: Int, oldSelEnd: Int, newSelStart: Int, newSelEnd: Int, candidatesStart: Int, candidatesEnd: Int) {
        super.onUpdateSelection(oldSelStart, oldSelEnd, newSelStart, newSelEnd, candidatesStart, candidatesEnd)
        composer.onUpdateSelection(oldSelStart, oldSelEnd, newSelStart, newSelEnd, candidatesStart, candidatesEnd)
    }

    /** A new field, or the same field starting over. */
    override fun onStartInput(attribute: EditorInfo?, restarting: Boolean) {
        super.onStartInput(attribute, restarting)
        // Passwords, addresses and fields that ask for no suggestions are typed plainly and never learned.
        val predict = canPredict(attribute) && KeyboardPrefs.flag(this, KeyboardPrefs.SUGGESTIONS)
        composer.start(
            selStart = attribute?.initialSelStart ?: -1,
            selEnd = attribute?.initialSelEnd ?: -1,
            predict = predict,
            autocorrect = KeyboardPrefs.flag(this, KeyboardPrefs.AUTOCORRECT),
            learn = ((attribute?.imeOptions ?: 0) and EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING) == 0,
        )
    }

    override fun onFinishInput() {
        super.onFinishInput()
        composer.stop()
    }

    private fun isPlainText(): Boolean {
        val type = currentInputEditorInfo?.inputType ?: return false
        if (type and InputType.TYPE_MASK_CLASS != InputType.TYPE_CLASS_TEXT) return false
        val variation = type and InputType.TYPE_MASK_VARIATION
        return variation != InputType.TYPE_TEXT_VARIATION_PASSWORD &&
            variation != InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD &&
            variation != InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD &&
            variation != InputType.TYPE_TEXT_VARIATION_URI &&
            variation != InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS &&
            variation != InputType.TYPE_TEXT_VARIATION_WEB_EMAIL_ADDRESS
    }

    /** Suggestions, composing text and learning only make sense in ordinary prose fields. */
    private fun canPredict(info: EditorInfo?): Boolean {
        val type = info?.inputType ?: return false
        if (type and InputType.TYPE_MASK_CLASS != InputType.TYPE_CLASS_TEXT) return false
        if (type and InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS != 0) return false
        val variation = type and InputType.TYPE_MASK_VARIATION
        return variation != InputType.TYPE_TEXT_VARIATION_PASSWORD &&
            variation != InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD &&
            variation != InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD &&
            variation != InputType.TYPE_TEXT_VARIATION_URI &&
            variation != InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS &&
            variation != InputType.TYPE_TEXT_VARIATION_WEB_EMAIL_ADDRESS &&
            variation != InputType.TYPE_TEXT_VARIATION_FILTER
    }

    private fun isPasswordField(): Boolean {
        val type = currentInputEditorInfo?.inputType ?: return false
        val variation = type and InputType.TYPE_MASK_VARIATION
        return when (type and InputType.TYPE_MASK_CLASS) {
            InputType.TYPE_CLASS_TEXT -> variation == InputType.TYPE_TEXT_VARIATION_PASSWORD ||
                variation == InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD ||
                variation == InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD
            InputType.TYPE_CLASS_NUMBER -> variation == InputType.TYPE_NUMBER_VARIATION_PASSWORD
            else -> false
        }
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
        // A word is typed in one language: close the one in progress first.
        composer.beforeOutsideAction()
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
        notePhysicalKey(event)

        // Physical typing goes straight to the app. A word started on screen ends here,
        // or the next committed character would replace it.
        composer.finish()
        composer.breakFlow()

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

        // Retype printable keys in the selected language. Never with a modifier other than
        // Shift held (those are shortcuts for the app), and never in a password field
        // (passwords are typed exactly as the hardware sends them).
        val shortcut = (event.metaState and OTHER_MODIFIERS) != 0
        if (!shortcut && state.language != Language.ENGLISH && !isPasswordField()) {
            val base = event.getUnicodeChar(0)
            if (base > 0 && (base and KeyCharacterMap.COMBINING_ACCENT) == 0 && base <= Char.MAX_VALUE.code) {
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
        keyboardView?.let { kv ->
            val wanted = if (KeyboardPrefs.layout(this) == "pc") PcLayout.rows else IpadLayout.rows
            if (kv.rows !== wanted) kv.rows = wanted
            kv.hapticsEnabled = KeyboardPrefs.flag(this, KeyboardPrefs.HAPTICS)
        }
        showEmoji(false)
        updateAutoShift()
        composer.refreshContext()
        render()
    }

    companion object {
        /** How long after a physical keystroke the on-screen keys stay tucked away. */
        private const val PHYSICAL_TYPING_MS = 5 * 60_000L

        /** Non-printing keys that still mean someone is typing on a physical keyboard. */
        private val TYPING_KEYS = setOf(
            KeyEvent.KEYCODE_DEL, KeyEvent.KEYCODE_FORWARD_DEL, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_TAB,
            KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN,
        )

        private const val CTRL = KeyEvent.META_CTRL_ON or KeyEvent.META_CTRL_LEFT_ON
        private const val ALT = KeyEvent.META_ALT_ON or KeyEvent.META_ALT_LEFT_ON
        private const val SHIFT = KeyEvent.META_SHIFT_ON or KeyEvent.META_SHIFT_LEFT_ON

        /** Any of these held on the physical keyboard makes the key a shortcut, not a letter. */
        private const val OTHER_MODIFIERS = KeyEvent.META_CTRL_MASK or KeyEvent.META_ALT_MASK or KeyEvent.META_META_MASK or
            KeyEvent.META_FUNCTION_ON or KeyEvent.META_SYM_ON

        /** Autofill chips: 40dp tall inside the 48dp shortcut bar. */
        private const val CHIP_HEIGHT_DP = 40f
    }
}

/** The one word engine of the process, shared by the keyboard and its settings page. */
object KeyboardWords {
    @Volatile
    private var engine: WordEngine? = null

    fun get(context: Context): WordEngine = engine ?: synchronized(this) {
        engine ?: create(context.applicationContext).also { engine = it }
    }

    /** Dictionaries and learned words load in the background; until then there is simply nothing to suggest. */
    private fun create(app: Context): WordEngine {
        val e = WordEngine(File(app.filesDir, "keyboard_words.txt"))
        Thread({
            runCatching { e.load(Language.ENGLISH, app.assets.open("words_en.txt")) }
            runCatching { e.loadValid(app.assets.open("words_en_more.txt")) }
            runCatching { e.load(Language.ARABIC, app.assets.open("words_ar.txt")) }
            runCatching { e.loadUser() }
        }, "bob-words-load").start()
        return e
    }

    /** Settings: forget every learned word and word pair. */
    fun forget(context: Context) = get(context).forget()
}

object KeyboardPrefs {
    const val FILE = "bob_keyboard"
    const val LANGUAGE = "language"

    /** Switches on the settings page, all on by default. */
    const val SUGGESTIONS = "suggestions"
    const val AUTOCORRECT = "autocorrect"
    const val HAPTICS = "haptics"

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
