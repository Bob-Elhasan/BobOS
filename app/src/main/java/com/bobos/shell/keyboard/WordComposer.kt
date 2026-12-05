package com.bobos.shell.keyboard

import android.view.inputmethod.ExtractedTextRequest
import android.view.inputmethod.InputConnection
import java.text.BreakIterator
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * Everything Bob Keyboard does to the text of a field from the on-screen keys:
 * the composing word, suggestions, autocorrect and its undo, and where the
 * cursor is. It talks to the editor only through [InputConnection] and to the
 * keyboard through [Host], so it can be driven by a fake editor in unit tests.
 *
 * The word being typed lives in two places: [composing] here and the composing
 * region in the editor. They must never disagree, so:
 *
 * - every action that is not "one more letter" or "one letter less" ends the
 *   word first ([commitWord] or [finish]);
 * - [onUpdateSelection] drops the word as soon as the editor shows the cursor
 *   somewhere this keyboard did not put it;
 * - a word is only ever started from what the editor says is before the cursor
 *   ([beginWord]), never from memory, so a wrong guess heals on the next letter.
 */
class WordComposer(
    private val words: WordEngine,
    private val host: Host,
    private val now: () -> Long,
) {
    interface Host {
        /** The editor, or null when there is none. */
        val connection: InputConnection?
        val language: Language

        /** Sends the Delete key to the editor, which knows about selections, emoji and joined characters. */
        fun sendDelete(ctrl: Boolean)

        /** Empty, or exactly three slots: left, middle (the main one), right. */
        fun showSuggestions(items: List<StripItem?>)

        /** The cursor was moved by something other than this keyboard. */
        fun cursorMoved()
    }

    /** The word in progress, exactly as the editor shows it as composing text. */
    private val composing = StringBuilder()

    /** Where the composing word starts in the text, or -1 when not known. */
    private var compStart = -1

    /** Where the selection should be after everything this keyboard has sent, or -1 when not known. */
    private var expStart = -1
    private var expEnd = -1

    /**
     * False when the expected selection is a guess: after a Delete key (which may
     * remove more than one character), or taken from a report that may have been
     * late. Before anything depends on the exact position, the editor is asked.
     */
    private var expTrusted = false
    private var lastEditAt = 0L
    private var lastMoveAt = 0L

    /** This field takes composing text and suggestions. */
    private var predictive = false
    private var autocorrectOn = false
    private var learnOk = false

    /** The editor threw composing text away; type plainly in this field. */
    private var composingBroken = false
    private var composeStrikes = 0

    /** The word before the cursor or before the composing word, for next-word ranking. */
    private var prevWord: String? = null

    /** The composing word starts a sentence, so its capital letter is not the user's choice. */
    private var wordAtSentenceStart = false

    /** The last key press replaced [typed] with [word]; backspace right now puts [typed] back. */
    private class AutoFix(val typed: String, val word: String, val separator: String, val prev: String?)
    private var lastAuto: AutoFix? = null

    /** The last thing typed was a suggestion plus a space the user did not type. */
    private var autoSpace = false
    private var lastSpaceAt = 0L

    val isComposing: Boolean get() = composing.isNotEmpty()

    /** The composing word, for tests and debugging. */
    val composingText: String get() = composing.toString()

    // ------------------------------------------------------------ lifecycle

    /**
     * A new field, or the same field starting over: nothing carries across.
     * [predict] is false for passwords, addresses and fields that ask for no
     * suggestions; they are typed plainly and nothing is learned from them.
     */
    fun start(selStart: Int, selEnd: Int, predict: Boolean, autocorrect: Boolean, learn: Boolean) {
        composing.setLength(0)
        compStart = -1
        composingBroken = false
        composeStrikes = 0
        prevWord = null
        wordAtSentenceStart = false
        breakFlow()
        expStart = if (selStart >= 0 && selEnd >= 0) selStart else -1
        expEnd = if (selStart >= 0 && selEnd >= 0) selEnd else -1
        expTrusted = expStart >= 0
        lastMoveAt = 0L
        predictive = predict
        autocorrectOn = predict && autocorrect
        learnOk = predict && learn
        show(emptyList())
    }

    /** The field is gone. The editor has already closed any composing text. */
    fun stop() {
        composing.setLength(0)
        compStart = -1
        breakFlow()
        show(emptyList())
    }

    /** Anything that is not typing ends the "just fixed" and "just picked" moments. */
    fun breakFlow() {
        lastAuto = null
        autoSpace = false
        lastSpaceAt = 0L
    }

    /** Something was sent whose effect on the cursor cannot be predicted (arrow keys, undo, paste). */
    fun selectionUnknown() {
        expStart = -1
        expEnd = -1
        expTrusted = false
        lastEditAt = now()
    }

    /**
     * Ends the word and the flow before an action the app handles itself. Call
     * [selectionUnknown] after sending it.
     */
    fun beforeOutsideAction() {
        finish()
        breakFlow()
        prevWord = null
        show(emptyList())
    }

    private fun selectionMoved(by: Int) {
        if (expStart >= 0) {
            val at = max(min(expStart, expEnd) + by, 0)
            expStart = at
            expEnd = at
        }
        lastEditAt = now()
    }

    private fun show(items: List<StripItem?>) = host.showSuggestions(items)

    // --------------------------------------------------------------- typing

    /** Types [out]: part of the composing word, a separator that ends it, or plain text. */
    fun type(out: String) {
        val ic = host.connection ?: return
        if (out.isEmpty()) return
        val closeUp = autoSpace
        breakFlow()
        if (predictive && !composingBroken && isWordText(out) && composeMore(ic, out)) return
        if (composing.isNotEmpty()) {
            commitWord(ic, out, fix = out.length == 1 && out[0] in SENTENCE_PUNCTUATION)
            return
        }
        if (closeUp && out.length == 1 && out[0] in CLOSING_PUNCTUATION && ic.getTextBeforeCursor(1, 0)?.toString() == " ") {
            // "word " from a picked suggestion, then a comma: the comma belongs right after the word.
            ic.deleteSurroundingText(1, 0)
            selectionMoved(-1)
        }
        ic.commitText(out, 1)
        selectionMoved(out.length)
        prevWord = null
        show(emptyList())
    }

    /** Text that is never part of a word: an emoji. */
    fun insert(text: String) {
        val ic = host.connection ?: return
        finish()
        breakFlow()
        ic.commitText(text, 1)
        selectionMoved(text.length)
        prevWord = null
    }

    /**
     * Space ends the composing word and may fix it. With [doublePeriod], two
     * quick spaces after a word type ". " (iOS).
     */
    fun space(doublePeriod: Boolean) {
        val ic = host.connection ?: return
        val t = now()
        autoSpace = false
        if (composing.isNotEmpty()) {
            commitWord(ic, " ", fix = true)
            lastSpaceAt = t
            return
        }
        lastAuto = null
        val before = ic.getTextBeforeCursor(2, 0)?.toString().orEmpty()
        if (doublePeriod && t - lastSpaceAt < DOUBLE_SPACE_MS && before.length == 2 && before[1] == ' ' && before[0].isLetterOrDigit()) {
            ic.deleteSurroundingText(1, 0)
            ic.commitText(". ", 1)
            selectionMoved(1)
            lastSpaceAt = 0L
            prevWord = null
            show(emptyList())
        } else {
            ic.commitText(" ", 1)
            selectionMoved(1)
            lastSpaceAt = t
            // A space after text that was not composed (a pasted or half-edited word): look again.
            refreshContext()
        }
    }

    /** Enter and the like take the word exactly as typed: in a chat it sends, and a sent fix cannot be undone. */
    fun commitAsTyped() {
        val ic = host.connection ?: return
        if (composing.isNotEmpty()) commitWord(ic, "", fix = false)
        breakFlow()
        prevWord = null
        show(emptyList())
    }

    /** Leaves the word in the text as typed and stops composing. Nothing is fixed or learned. */
    fun finish() {
        if (composing.isEmpty()) return
        host.connection?.finishComposingText()
        composing.setLength(0)
        compStart = -1
        lastEditAt = now()
        show(emptyList())
    }

    fun backspace(ctrl: Boolean) {
        val ic = host.connection ?: return
        val fixed = lastAuto
        breakFlow()
        if (fixed != null && !ctrl && undoFix(ic, fixed)) return
        if (composing.isNotEmpty() && !ctrl) {
            composing.setLength(composing.offsetByCodePoints(composing.length, -1))
            if (composing.isEmpty()) {
                ic.commitText("", 1)
                if (compStart >= 0) {
                    expStart = compStart
                    expEnd = compStart
                }
                compStart = -1
            } else {
                ic.setComposingText(composing, 1)
                if (compStart >= 0) {
                    expStart = compStart + composing.length
                    expEnd = expStart
                }
            }
            lastEditAt = now()
            updateSuggestions()
            return
        }
        finish()
        val known = !ctrl && expStart > 0 && expStart == expEnd
        host.sendDelete(ctrl)
        if (known) selectionMoved(-1) else selectionUnknown()
        // Usually one character, but an emoji or a joined character is more.
        expTrusted = false
        prevWord = null
        show(emptyList())
    }

    /** Backspace right after an automatic fix: put back exactly what was typed, and remember the word. */
    private fun undoFix(ic: InputConnection, fixed: AutoFix): Boolean {
        val sent = fixed.word + fixed.separator
        if (ic.getTextBeforeCursor(sent.length, 0)?.toString() != sent) return false
        ic.beginBatchEdit()
        ic.deleteSurroundingText(sent.length, 0)
        ic.commitText(fixed.typed + fixed.separator, 1)
        ic.endBatchEdit()
        selectionMoved(fixed.typed.length - fixed.word.length)
        if (learnOk) {
            words.unlearn(fixed.word, fixed.prev)
            words.keep(fixed.typed)
        }
        prevWord = if (fixed.separator == " ") fixed.typed else null
        updateSuggestions()
        return true
    }

    /** Backspace held for a while: delete the word before the cursor, with the spaces after it. */
    fun deleteWord() {
        val ic = host.connection ?: return
        breakFlow()
        if (composing.isNotEmpty()) {
            composing.setLength(0)
            ic.commitText("", 1)
            if (compStart >= 0) {
                expStart = compStart
                expEnd = compStart
            }
            compStart = -1
            lastEditAt = now()
            show(emptyList())
            return
        }
        prevWord = null
        show(emptyList())
        val before = ic.getTextBeforeCursor(CONTEXT_CHARS, 0)?.toString()
        if (before != null && before.isEmpty()) return
        var i = before?.length ?: 0
        if (before != null && (expStart < 0 || expStart == expEnd)) {
            while (i > 0 && (before[i - 1] == ' ' || before[i - 1] == '\u00A0')) i--
            while (i > 0 && (before[i - 1].isLetterOrDigit() || isWordChar(before[i - 1]))) i--
        }
        val n = (before?.length ?: 0) - i
        if (n <= 0) {
            // Punctuation, an emoji, a line break, a selection: one Delete, the editor's way.
            host.sendDelete(false)
            selectionUnknown()
        } else {
            ic.deleteSurroundingText(n, 0)
            selectionMoved(-n)
        }
    }

    /** A tap on a word in the bar: it replaces the word in progress and is followed by a space. */
    fun pick(item: StripItem) {
        val ic = host.connection ?: return
        val wasComposing = composing.isNotEmpty()
        breakFlow()
        ic.commitText(item.word + " ", 1)
        if (wasComposing) {
            if (compStart >= 0) {
                expStart = compStart + item.word.length + 1
                expEnd = expStart
            }
            lastEditAt = now()
        } else {
            selectionMoved(item.word.length + 1)
        }
        if (learnOk) {
            words.learn(item.word, prevWord, wasComposing && wordAtSentenceStart)
            // Choosing the word as typed says "this is a word": do not fix it next time.
            if (item.asTyped) words.keep(item.word)
        }
        composing.setLength(0)
        compStart = -1
        wordAtSentenceStart = false
        prevWord = item.word
        autoSpace = true
        updateSuggestions()
    }

    // ---------------------------------------------------------------- words

    private fun isMark(c: Char) = Character.getType(c) == Character.NON_SPACING_MARK.toInt()

    private fun isWordChar(c: Char) = c.isLetter() || c == '\'' || c == '’' || isMark(c)

    /** Letters always belong to a word. Apostrophes and vowel marks only continue one. */
    private fun isWordText(out: String): Boolean {
        if (out.all { it.isLetter() }) return true
        return composing.isNotEmpty() && out.all { isWordChar(it) }
    }

    /** Adds [out] to the composing word, starting one if needed. False: this text must be typed plainly. */
    private fun composeMore(ic: InputConnection, out: String): Boolean {
        ic.beginBatchEdit()
        val ok = composing.isNotEmpty() || beginWord(ic)
        if (ok) {
            composing.append(out)
            ic.setComposingText(composing, 1)
            if (compStart >= 0) {
                expStart = compStart + composing.length
                expEnd = expStart
            } else {
                selectionUnknown()
            }
            lastEditAt = now()
        }
        ic.endBatchEdit()
        if (ok) updateSuggestions()
        return ok
    }

    /**
     * Decides how a new word starts, from the text the editor reports before the
     * cursor. At a word boundary: a fresh composing word. Right after letters:
     * that word is taken back into composing (deleted and re-sent as composing
     * text), so suggestions and correction see the whole word. In the middle or
     * in front of a word, after a digit, or inside an address: false, type plainly.
     */
    private fun beginWord(ic: InputConnection): Boolean {
        // A word needs a known start, or late reports about it cannot be told from real cursor moves.
        locate(ic)
        val before = ic.getTextBeforeCursor(CONTEXT_CHARS, 0)?.toString() ?: return false
        // Never in front of a letter: that is editing the start of a word, not typing a new one.
        val after = ic.getTextAfterCursor(1, 0) ?: return false
        if (after.isNotEmpty() && (after[0].isLetterOrDigit() || isMark(after[0]))) return false
        var start = before.length
        while (start > 0 && isWordChar(before[start - 1])) start--
        val boundary = before.getOrNull(start - 1)
        if (boundary != null && (boundary.isLetterOrDigit() || boundary in JOINERS)) return false
        // Apostrophes in front of the letters are opening quotes, not part of the word.
        while (start < before.length && !before[start].isLetter()) start++
        val run = before.substring(start)
        if (run.isNotEmpty()) {
            if (run.length > MAX_RECOMPOSE || (start == 0 && before.length >= CONTEXT_CHARS)) return false
            if (WordEngine.scriptOf(run) != host.language) return false
            // Only with a plain cursor at the end of the word; never in the middle of one.
            if (expStart >= 0 && expStart != expEnd) return false
            if (!ic.getSelectedText(0).isNullOrEmpty()) return false
            ic.deleteSurroundingText(run.length, 0)
            composing.append(run)
        }
        compStart = if (expStart >= 0 && expTrusted) max(min(expStart, expEnd) - run.length, 0) else -1
        readContext(before.substring(0, start))
        return true
    }

    /**
     * When the cursor position is not known for sure (the app did not say where
     * it starts, or a Delete, arrow key or paste has just gone out), asks the
     * editor. One extra round trip, only in that case. The answer comes after
     * everything sent so far, so it is exact. Editors that cannot answer leave
     * the position untrusted.
     */
    private fun locate(ic: InputConnection) {
        if (expStart >= 0 && expTrusted) return
        val extracted = ic.getExtractedText(ExtractedTextRequest(), 0) ?: return
        if (extracted.selectionStart < 0 || extracted.selectionEnd < 0) return
        expStart = extracted.startOffset + extracted.selectionStart
        expEnd = extracted.startOffset + extracted.selectionEnd
        expTrusted = true
    }

    /** Works out the previous word and whether a sentence starts here, from the text before a word. */
    private fun readContext(before: String) {
        val trimmed = before.trimEnd(' ', '\u00A0')
        wordAtSentenceStart = trimmed.isEmpty() || trimmed.last() in SENTENCE_ENDS
        prevWord = if (trimmed.length < before.length && trimmed.isNotEmpty() && isWordChar(trimmed.last())) {
            trimmed.takeLastWhile { isWordChar(it) }.trim('\'', '’').takeIf { it.isNotEmpty() }
        } else null
    }

    /** A capital the user chose in the middle of a sentence means a name: leave it alone. */
    private fun mayFix(typed: String) = !(typed[0].isUpperCase() && !wordAtSentenceStart)

    private fun fixFor(typed: String): String? =
        if (autocorrectOn && mayFix(typed)) words.correction(typed, prevWord, host.language)?.takeIf { it != typed } else null

    /**
     * Ends the composing word with [separator] after it, in one edit. With [fix]
     * a clear typo is replaced; backspace straight after puts the typed word back.
     */
    private fun commitWord(ic: InputConnection, separator: String, fix: Boolean) {
        val typed = composing.toString()
        val prev = prevWord
        val better = if (fix) fixFor(typed) else null
        val word = better ?: typed
        ic.commitText(word + separator, 1)
        if (compStart >= 0) {
            expStart = compStart + word.length + separator.length
            expEnd = expStart
        }
        lastEditAt = now()
        if (learnOk) words.learn(word, prev, wordAtSentenceStart)
        lastAuto = if (better != null) AutoFix(typed, better, separator, prev) else null
        composing.setLength(0)
        compStart = -1
        wordAtSentenceStart = false
        prevWord = if (separator == " ") word else null
        if (separator == " ") updateSuggestions() else show(emptyList())
    }

    // ---------------------------------------------------------- suggestions

    /** Best in the middle, second on the left, third on the right. */
    private fun slots(list: List<String>): List<StripItem?> =
        if (list.isEmpty()) emptyList()
        else listOf(list.getOrNull(1)?.let { StripItem(it) }, StripItem(list[0]), list.getOrNull(2)?.let { StripItem(it) })

    /** Fills the bar for the current state: completions while a word is typed, next words after one. */
    fun updateSuggestions() {
        if (!predictive) return show(emptyList())
        val language = host.language
        if (composing.isEmpty()) return show(slots(words.suggest("", prevWord, language)))
        val typed = composing.toString()
        val better = fixFor(typed)
        val more = words.suggest(typed, prevWord, language).filter { it != typed }
        if (better == null) return show(slots(more))
        // Space will type the middle word; the left one keeps what was typed.
        show(listOf(StripItem(typed, asTyped = true), StripItem(better, correction = true), more.firstOrNull { it != better }?.let { StripItem(it) }))
    }

    /** The cursor is somewhere new: work out the previous word again and offer what follows it. */
    fun refreshContext() {
        if (!predictive || composing.isNotEmpty()) return
        val before = host.connection?.getTextBeforeCursor(CONTEXT_CHARS, 0)?.toString()
        if (before == null || (before.isNotEmpty() && (isWordChar(before.last()) || before.last().isDigit()))) {
            prevWord = null
            show(emptyList())
            return
        }
        readContext(before)
        updateSuggestions()
    }

    // --------------------------------------------------------------- cursor

    /**
     * Moves a collapsed cursor [dx] characters with setSelection, clamped to the
     * text. Returns false when the arrow keys should do it instead: the editor
     * cannot say where the cursor is, there is a selection, or the text nearby is right-to-left
     * (there "right" is not "forward", and the editor knows which way to go).
     * Call with the word already finished.
     */
    fun moveCursorBy(dx: Int): Boolean {
        val ic = host.connection ?: return false
        if (dx == 0) return false
        // Each new slide starts from where the editor says the cursor is, not from memory.
        val t = now()
        if (t - lastMoveAt > MOVE_GESTURE_MS) expTrusted = false
        lastMoveAt = t
        locate(ic)
        if (!expTrusted || expStart < 0 || expStart != expEnd) return false
        val steps = abs(dx)
        val want = steps * 8 + 16
        val text = (if (dx > 0) ic.getTextAfterCursor(want, 0) else ic.getTextBeforeCursor(want, 0))?.toString() ?: return false
        if (text.any { isRightToLeft(it) }) return false
        // Step over whole characters, so the cursor never lands inside an emoji.
        val chars = BreakIterator.getCharacterInstance()
        chars.setText(text)
        var pos = if (dx > 0) 0 else text.length
        for (i in 0 until steps) {
            val next = if (dx > 0) chars.following(pos) else chars.preceding(pos)
            if (next == BreakIterator.DONE) break
            pos = next
        }
        val delta = if (dx > 0) pos else pos - text.length
        if (delta == 0) return true
        val target = expStart + delta
        if (target < 0) return false
        ic.setSelection(target, target)
        expStart = target
        expEnd = target
        lastEditAt = now()
        return true
    }

    private fun isRightToLeft(c: Char) = c in '\u0590'..'\u08FF' || c in '\uFB1D'..'\uFEFC'

    /**
     * True when a selection report is (or may be) the echo of this keyboard's own
     * edits arriving late, not something the user or the app did. Same rule as
     * the AOSP keyboard: the report matches where we expect to be, or is a cursor
     * on the way from the old position to the expected one.
     */
    private fun isOwnEcho(oldStart: Int, oldEnd: Int, newStart: Int, newEnd: Int): Boolean {
        if (expStart < 0) return false
        if (expStart == newStart && expEnd == newEnd) return true
        if (expStart == oldStart && expEnd == oldEnd && (oldStart != newStart || oldEnd != newEnd)) return false
        return newStart == newEnd &&
            (newStart - oldStart).toLong() * (expStart - newStart) >= 0 &&
            (newEnd - oldEnd).toLong() * (expEnd - newEnd) >= 0
    }

    /** The editor reports its selection and composing region. Reports can arrive late, after more typing. */
    fun onUpdateSelection(oldSelStart: Int, oldSelEnd: Int, newSelStart: Int, newSelEnd: Int, candidatesStart: Int, candidatesEnd: Int) {
        val echo = isOwnEcho(oldSelStart, oldSelEnd, newSelStart, newSelEnd)
        val collapsed = newSelStart == newSelEnd
        if (composing.isNotEmpty()) {
            if (candidatesStart >= 0 && candidatesEnd >= 0) {
                val from = min(candidatesStart, candidatesEnd)
                val to = max(candidatesStart, candidatesEnd)
                // A late report about an earlier word, sent before this one began.
                if (compStart >= 0 && to <= compStart) return
                if (collapsed && newSelStart == to) {
                    // With the start unknown there is no telling which word this report is about.
                    if (compStart < 0) return
                    // Our composing text with the cursor at its end. The start never moves while
                    // the word is typed, so even a late report tells exactly where we are now.
                    compStart = from
                    expStart = from + composing.length
                    expEnd = expStart
                    expTrusted = true
                    return
                }
                // The cursor left the word: a tap, an arrow key, the app.
                return dropComposing(newSelStart, newSelEnd)
            }
            // The editor shows no composing text although a word is in progress.
            if (compStart < 0) return
            if (collapsed && newSelStart > compStart && newSelStart == expStart) {
                // It has the letters, right where we expect the cursor, but no composing
                // region: this editor does not keep composing text.
                if (++composeStrikes >= MAX_COMPOSE_STRIKES) composingBroken = true
                return dropComposing(newSelStart, newSelEnd)
            }
            if (echo) return
            return dropComposing(newSelStart, newSelEnd)
        }
        if (echo) return
        val t = now()
        // In the middle of a trackpad slide the position was just read from the editor, so
        // a report that disagrees is most likely an older one catching up. Do not follow
        // it, but ask the editor again before the next move in case it was real.
        if (t - lastMoveAt < MOVE_GESTURE_MS) {
            expTrusted = false
            return
        }
        val wasKnown = expStart >= 0
        val quiet = t - lastEditAt > OWN_EDIT_GRACE_MS
        expStart = newSelStart
        expEnd = newSelEnd
        // Right after our own edits this may be an older report, so it is only a guess.
        expTrusted = quiet
        // With the position unknown, a report right after our own edit is most likely its echo.
        if (wasKnown || quiet) cursorMovedElsewhere()
    }

    /** The editor and [composing] no longer agree: keep the text, forget the word. */
    private fun dropComposing(selStart: Int, selEnd: Int) {
        composing.setLength(0)
        compStart = -1
        host.connection?.finishComposingText()
        expStart = selStart
        expEnd = selEnd
        expTrusted = false
        cursorMovedElsewhere()
    }

    private fun cursorMovedElsewhere() {
        breakFlow()
        host.cursorMoved()
    }

    private companion object {
        /** How much text before the cursor is read to find the word and sentence around it. */
        const val CONTEXT_CHARS = 64
        const val MAX_RECOMPOSE = 32

        /** After this many times an editor threw composing text away, stop composing in that field. */
        const val MAX_COMPOSE_STRIKES = 3

        /** A selection report this soon after our own edit, with the position unknown, is taken as its echo. */
        const val OWN_EDIT_GRACE_MS = 400L
        const val DOUBLE_SPACE_MS = 450L

        /** Trackpad moves closer together than this belong to one slide. */
        const val MOVE_GESTURE_MS = 500L

        /** Typing one of these after a word may fix the word. */
        const val SENTENCE_PUNCTUATION = ".,!?;:،؟؛"
        const val SENTENCE_ENDS = ".!?؟…\n"

        /** These close up to the word before them, so the space added after a picked suggestion goes. */
        const val CLOSING_PUNCTUATION = ".,!?;:،؟؛)]}"

        /** After one of these the next letters belong to an address, a path or a number, not a word. */
        const val JOINERS = "@._/-:\\#&=+~%$"
    }
}
