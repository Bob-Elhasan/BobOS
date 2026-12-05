package com.bobos.shell

import android.view.inputmethod.ExtractedText
import android.view.inputmethod.InputConnection
import com.bobos.shell.keyboard.Language
import com.bobos.shell.keyboard.StripItem
import com.bobos.shell.keyboard.WordComposer
import com.bobos.shell.keyboard.WordEngine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.lang.reflect.Proxy
import kotlin.random.Random

/**
 * Drives [WordComposer] against a fake editor that behaves like a TextView:
 * it keeps text, a selection and a composing region, and reports selection
 * changes back after the keyboard's call has returned, as a real app does:
 * either straight after each key, or late (a busy app).
 */
class WordComposerTest {

    /** A text field. Reports are queued and delivered by [flush], never in the middle of a call. */
    private class Editor(initial: String = "", cursor: Int = initial.length) {
        val text = StringBuilder(initial)
        var selStart = cursor
        var selEnd = cursor
        var compStart = -1
        var compEnd = -1
        var keepsComposing = true
        /** False: an editor that cannot say where its cursor is. */
        var extracts = true
        var onReport: (IntArray) -> Unit = {}
        val pending = ArrayDeque<IntArray>()
        private var batch = 0
        private var before = IntArray(4)

        val composingText: String get() = if (compStart < 0) "" else text.substring(compStart, compEnd)

        private fun state() = intArrayOf(selStart, selEnd, compStart, compEnd)

        private fun <T> edit(block: () -> T): T {
            if (batch == 0) before = state()
            val r = block()
            if (batch == 0) report()
            return r
        }

        private fun report() {
            val now = state()
            if (now.contentEquals(before)) return
            pending.addLast(intArrayOf(before[0], before[1], selStart, selEnd, compStart, compEnd))
        }

        fun flush(count: Int = Int.MAX_VALUE) {
            var n = count
            while (n-- > 0 && pending.isNotEmpty()) onReport(pending.removeFirst())
        }

        private fun replace(from: Int, to: Int, with: String, composing: Boolean) {
            text.replace(from, to, with)
            selStart = from + with.length
            selEnd = selStart
            if (composing && with.isNotEmpty() && keepsComposing) {
                compStart = from
                compEnd = from + with.length
            } else {
                compStart = -1
                compEnd = -1
            }
        }

        private fun target(): Pair<Int, Int> =
            if (compStart >= 0) compStart to compEnd else minOf(selStart, selEnd) to maxOf(selStart, selEnd)

        /** The user taps in the text: the cursor moves, composing text stays marked, as in a TextView. */
        fun tap(at: Int) = edit {
            selStart = at.coerceIn(0, text.length)
            selEnd = selStart
        }

        /** An arrow key, handled by the editor itself. */
        fun arrow(dx: Int) = edit {
            selStart = (selStart + dx).coerceIn(0, text.length)
            selEnd = selStart
        }

        /** The Delete key, handled by the editor itself. */
        fun deleteKey() = edit {
            var a = minOf(selStart, selEnd)
            val b = maxOf(selStart, selEnd)
            if (a == b) a = maxOf(a - 1, 0)
            text.delete(a, b)
            selStart = a
            selEnd = a
            if (compStart >= 0) {
                val removed = b - a
                if (compEnd > a) compEnd = maxOf(compEnd - removed, a)
                if (compStart >= compEnd) {
                    compStart = -1
                    compEnd = -1
                }
            }
        }

        val connection: InputConnection = Proxy.newProxyInstance(
            InputConnection::class.java.classLoader, arrayOf(InputConnection::class.java),
        ) { _, method, args ->
            when (method.name) {
                "getTextBeforeCursor" -> {
                    val at = minOf(selStart, selEnd)
                    text.substring(maxOf(0, at - args[0] as Int), at)
                }
                "getTextAfterCursor" -> {
                    val at = maxOf(selStart, selEnd)
                    text.substring(at, minOf(text.length, at + args[0] as Int))
                }
                "getExtractedText" -> if (!extracts) null else ExtractedText().also {
                    it.startOffset = 0
                    it.selectionStart = selStart
                    it.selectionEnd = selEnd
                }
                "getSelectedText" -> if (selStart == selEnd) null else text.substring(minOf(selStart, selEnd), maxOf(selStart, selEnd))
                "setComposingText" -> edit { val (a, b) = target(); replace(a, b, args[0].toString(), composing = true); true }
                "commitText" -> edit { val (a, b) = target(); replace(a, b, args[0].toString(), composing = false); true }
                "finishComposingText" -> edit { compStart = -1; compEnd = -1; true }
                "deleteSurroundingText" -> edit {
                    // Like BaseInputConnection: around the selection, leaving composing text alone.
                    var a = minOf(selStart, selEnd)
                    var b = maxOf(selStart, selEnd)
                    if (compStart >= 0) {
                        a = minOf(a, compStart)
                        b = maxOf(b, compEnd)
                    }
                    val after = minOf(args[1] as Int, text.length - b)
                    text.delete(b, b + after)
                    val beforeCount = minOf(args[0] as Int, a)
                    text.delete(a - beforeCount, a)
                    selStart -= beforeCount
                    selEnd -= beforeCount
                    if (compStart >= 0) {
                        compStart -= beforeCount
                        compEnd -= beforeCount
                    }
                    true
                }
                "setSelection" -> edit {
                    selStart = (args[0] as Int).coerceIn(0, text.length)
                    selEnd = (args[1] as Int).coerceIn(0, text.length)
                    true
                }
                "beginBatchEdit" -> {
                    if (batch++ == 0) before = state()
                    true
                }
                "endBatchEdit" -> {
                    if (--batch == 0) report()
                    batch > 0
                }
                else -> when (method.returnType) {
                    java.lang.Boolean.TYPE -> true
                    java.lang.Integer.TYPE -> 0
                    else -> null
                }
            }
        } as InputConnection
    }

    private class Rig(
        initial: String = "",
        cursor: Int = initial.length,
        autocorrect: Boolean = true,
        predict: Boolean = true,
        knownSelection: Boolean = true,
        var language: Language = Language.ENGLISH,
    ) {
        val editor = Editor(initial, cursor)
        val words = engine
        var clock = 1_000L
        var strip: List<StripItem?> = emptyList()
        var moves = 0
        val composer: WordComposer = WordComposer(
            words,
            object : WordComposer.Host {
                override val connection: InputConnection get() = editor.connection
                override val language: Language get() = this@Rig.language
                override fun sendDelete(ctrl: Boolean) = editor.deleteKey()
                override fun showSuggestions(items: List<StripItem?>) { strip = items }
                override fun cursorMoved() { moves++; composer.refreshContext() }
            },
            now = { clock },
        )

        init {
            editor.onReport = { r -> composer.onUpdateSelection(r[0], r[1], r[2], r[3], r[4], r[5]) }
            composer.start(if (knownSelection) cursor else -1, if (knownSelection) cursor else -1, predict, autocorrect, learn = true)
        }

        val text: String get() = editor.text.toString()

        /** True: the editor's reports wait until [Editor.flush] is called, as when an app is busy. */
        var lag = false

        /** One action of the keyboard; the editor's reports follow it unless they lag. */
        fun <T> act(block: WordComposer.() -> T): T {
            val r = composer.block()
            if (!lag) editor.flush()
            return r
        }

        /** Types a string the way the keys do: letters, space, anything else. */
        fun type(s: String, gapMs: Long = 120, doublePeriod: Boolean = true) {
            for (c in s) {
                clock += gapMs
                act { if (c == ' ') space(doublePeriod) else type(c.toString()) }
            }
        }

        fun backspace(times: Int = 1) = repeat(times) { clock += 120; act { backspace(false) } }

        /** The user taps in the text. People are slow: every report has arrived before and after. */
        fun tap(at: Int) {
            editor.flush()
            clock += 1_000
            editor.tap(at)
            editor.flush()
        }

        fun select(from: Int, to: Int) {
            editor.flush()
            clock += 1_000
            editor.connection.setSelection(from, to)
            editor.flush()
        }

        fun inSync() {
            editor.flush()
            assertEquals("composing text", editor.composingText, composer.composingText)
        }
    }

    private companion object {
        /** Fresh engine with the shipped dictionaries; learning does not leak between tests. */
        val engine: WordEngine
            get() = WordEngine().also { e ->
                fun asset(name: String) = listOf(File("src/main/assets/$name"), File("app/src/main/assets/$name")).first { it.exists() }
                e.load(Language.ENGLISH, asset("words_en.txt").inputStream())
                e.loadValid(asset("words_en_more.txt").inputStream())
                e.load(Language.ARABIC, asset("words_ar.txt").inputStream())
            }
    }

    // ------------------------------------------------------------- composing

    @Test
    fun wordIsComposingUntilSpace() {
        val r = Rig()
        r.type("hel")
        assertEquals("hel", r.text)
        assertEquals("hel", r.editor.composingText)
        assertEquals("hel", r.composer.composingText)
        r.type("lo ")
        assertEquals("hello ", r.text)
        assertEquals("", r.editor.composingText)
        assertFalse(r.composer.isComposing)
    }

    @Test
    fun backspaceEditsTheComposingWord() {
        val r = Rig()
        r.type("helo")
        r.backspace()
        assertEquals("hel", r.editor.composingText)
        r.backspace(3)
        assertEquals("", r.text)
        assertFalse(r.composer.isComposing)
        r.inSync()
        r.backspace()
        assertEquals("", r.text)
        r.type("ok ")
        assertEquals("ok ", r.text)
    }

    @Test
    fun punctuationEndsTheWord() {
        val r = Rig()
        r.type("hello, world. ")
        assertEquals("hello, world. ", r.text)
        r.inSync()
    }

    @Test
    fun apostropheStaysInsideTheWord() {
        val r = Rig()
        r.type("don't")
        assertEquals("don't", r.editor.composingText)
        r.type(" ")
        assertEquals("don't ", r.text)
    }

    @Test
    fun digitsAndAddressesAreTypedPlainly() {
        val r = Rig()
        r.type("mail bob@gmial.com now")
        assertEquals("mail bob@gmial.com now", r.text)
        val s = Rig()
        s.type("h2o x86 ")
        assertEquals("h2o x86 ", s.text)
    }

    @Test
    fun tapElsewhereEndsTheWord() {
        val r = Rig()
        r.type("hello wor")
        r.tap(0)
        assertFalse(r.composer.isComposing)
        assertEquals("", r.editor.composingText)
        // Now in front of a letter: typed plainly, the old word is not touched.
        r.type("x")
        assertEquals("xhello wor", r.text)
        assertFalse(r.composer.isComposing)
        r.inSync()
    }

    @Test
    fun tapInsideTheComposingWordEndsIt() {
        val r = Rig()
        r.type("hello")
        r.tap(2)
        assertFalse(r.composer.isComposing)
        r.type("y")
        assertEquals("heyllo", r.text)
        r.backspace()
        assertEquals("hello", r.text)
    }

    @Test
    fun typingAtTheEndOfAnExistingWordTakesItOver() {
        val r = Rig("say hello")
        r.type("s")
        assertEquals("say hellos", r.text)
        assertEquals("hellos", r.editor.composingText)
        assertEquals("hellos", r.composer.composingText)
        r.backspace()
        r.type(" ")
        assertEquals("say hello ", r.text)
        r.inSync()
    }

    @Test
    fun typingInTheMiddleOfAWordIsPlain() {
        val r = Rig("helo", cursor = 3)
        r.type("l")
        assertEquals("hello", r.text)
        assertFalse(r.composer.isComposing)
    }

    @Test
    fun typingOverASelectionReplacesIt() {
        val r = Rig("one two three")
        r.select(4, 7)
        r.type("four")
        assertEquals("one four three", r.text)
        assertEquals("four", r.editor.composingText)
        r.inSync()
    }

    @Test
    fun deleteAfterWordThenKeepTyping() {
        val r = Rig(autocorrect = false)
        r.type("hello ")
        r.backspace(2)
        assertEquals("hell", r.text)
        assertFalse(r.composer.isComposing)
        r.type("p")
        // The word under the cursor is composing again, so suggestions see all of it.
        assertEquals("hellp", r.composer.composingText)
        assertEquals("hellp", r.editor.composingText)
        r.type(" ")
        assertEquals("hellp ", r.text)
        r.inSync()
    }

    @Test
    fun finishKeepsTheTextAndStopsComposing() {
        val r = Rig()
        r.type("hel")
        r.act { finish() }
        assertEquals("hel", r.text)
        assertEquals("", r.editor.composingText)
        assertFalse(r.composer.isComposing)
        assertTrue(r.strip.isEmpty())
    }

    @Test
    fun plainFieldsNeverCompose() {
        val r = Rig(predict = false)
        r.type("teh pasword ")
        assertEquals("teh pasword ", r.text)
        assertTrue(r.strip.isEmpty())
        assertFalse(r.words.isKnown("pasword"))
        r.backspace(3)
        assertEquals("teh paswo", r.text)
    }

    @Test
    fun emojiEndsTheWord() {
        val r = Rig()
        r.type("hi")
        r.act { insert("😀") }
        assertEquals("hi😀", r.text)
        assertFalse(r.composer.isComposing)
        r.type(" ok ")
        assertEquals("hi😀 ok ", r.text)
        r.inSync()
    }

    // ----------------------------------------------------------- autocorrect

    @Test
    fun spaceFixesAClearTypo() {
        val r = Rig()
        r.type("teh ")
        assertEquals("the ", r.text)
        r.type("wprd. ")
        assertEquals("the word. ", r.text)
    }

    @Test
    fun backspaceRightAfterAFixPutsTheTypedWordBack() {
        val r = Rig()
        r.type("teh ")
        assertEquals("the ", r.text)
        r.backspace()
        assertEquals("teh ", r.text)
        assertTrue(r.words.isKnown("teh"))
        // Not fixed again, now or later.
        r.type("teh ")
        assertEquals("teh teh ", r.text)
        r.inSync()
    }

    @Test
    fun undoIsOnlyForTheVeryNextKey() {
        val r = Rig()
        r.type("teh x")
        r.backspace()
        r.backspace()
        assertEquals("the", r.text)
        val s = Rig()
        s.type("teh ")
        s.tap(0)
        s.tap(4)
        s.backspace()
        assertEquals("the", s.text)
    }

    @Test
    fun autocorrectOffLeavesWordsAlone() {
        val r = Rig(autocorrect = false)
        r.type("teh wprd ")
        assertEquals("teh wprd ", r.text)
    }

    @Test
    fun capitalInMidSentenceIsLeftAlone() {
        val r = Rig()
        r.type("i saw Teh ")
        assertEquals("I saw Teh ", r.text)
        val s = Rig()
        s.type("Teh end. Teh ")
        assertEquals("The end. The ", s.text)
    }

    @Test
    fun enterTakesTheWordAsTyped() {
        val r = Rig()
        r.type("teh")
        r.act { commitAsTyped() }
        assertEquals("teh", r.text)
        assertEquals("", r.editor.composingText)
    }

    @Test
    fun stripShowsTheFixInTheMiddleAndTheTypedWordOnTheLeft() {
        val r = Rig()
        r.type("teh")
        assertEquals(3, r.strip.size)
        assertEquals(StripItem("teh", asTyped = true), r.strip[0])
        assertEquals(StripItem("the", correction = true), r.strip[1])
        // Keeping the typed word.
        r.act { pick(r.strip[0]!!) }
        assertEquals("teh ", r.text)
        assertTrue(r.words.isKnown("teh"))
    }

    // ----------------------------------------------------------- suggestions

    @Test
    fun stripCompletesAndPicksWithASpace() {
        val r = Rig()
        r.type("tomor")
        val middle = r.strip[1]!!
        assertEquals("tomorrow", middle.word)
        r.act { pick(middle) }
        assertEquals("tomorrow ", r.text)
        assertFalse(r.composer.isComposing)
        // A comma closes up to the word.
        r.type(",")
        assertEquals("tomorrow,", r.text)
        r.inSync()
    }

    @Test
    fun nextWordsAfterASpace() {
        val r = Rig()
        r.type("thank ")
        assertEquals("you", r.strip[1]!!.word)
        r.act { pick(r.strip[1]!!) }
        assertEquals("thank you ", r.text)
    }

    @Test
    fun nothingToSuggestMeansAnEmptyStrip() {
        val r = Rig()
        r.type("zzzzqq")
        assertTrue(r.strip.isEmpty())
        r.type(" ")
        assertTrue(r.strip.isEmpty())
    }

    @Test
    fun learnsWordsAndPairs() {
        val r = Rig()
        repeat(3) { r.type("bobos zamalek ") }
        assertTrue(r.words.isKnown("bobos"))
        r.type("bobos ")
        assertEquals("zamalek", r.strip[1]!!.word)
        r.type("bob")
        assertTrue(r.strip.any { it?.word == "bobos" })
    }

    @Test
    fun doubleSpaceTypesAPeriod() {
        val r = Rig()
        r.type("hello ")
        r.type(" ")
        assertEquals("hello. ", r.text)
        val s = Rig()
        s.type("hello ")
        s.clock += 5_000
        s.type(" ")
        assertEquals("hello  ", s.text)
    }

    @Test
    fun arabicComposesAndCompletes() {
        val r = Rig(language = Language.ARABIC)
        r.type("الحم")
        assertEquals("الحم", r.editor.composingText)
        assertTrue(r.strip.any { it?.word == "الحمد" })
        r.type(" ")
        assertEquals("الحم ", r.text)
        // Arabic typed after an English word does not take that word over.
        val s = Rig("hello", language = Language.ARABIC)
        s.type("ا")
        assertEquals("helloا", s.text)
        assertFalse(s.composer.isComposing)
    }

    // --------------------------------------------------------------- cursor

    @Test
    fun deleteWordRemovesAWordAtATime() {
        val r = Rig("one two, three  ")
        r.act { deleteWord() }
        assertEquals("one two, ", r.text)
        r.act { deleteWord() }
        assertEquals("one two,", r.text)
        r.act { deleteWord() }
        assertEquals("one two", r.text)
        r.act { deleteWord() }
        assertEquals("one ", r.text)
        r.type("tw")
        r.act { deleteWord() }
        assertEquals("one ", r.text)
        assertFalse(r.composer.isComposing)
        r.inSync()
    }

    @Test
    fun trackpadMovesWithSetSelectionAndClamps() {
        val r = Rig("hello 😀 world", cursor = 6)
        assertTrue(r.act { moveCursorBy(1) })
        // One step crosses the whole emoji.
        assertEquals(8, r.editor.selStart)
        assertTrue(r.act { moveCursorBy(-3) })
        assertEquals(4, r.editor.selStart)
        assertTrue(r.act { moveCursorBy(-50) })
        assertEquals(0, r.editor.selStart)
        assertTrue(r.act { moveCursorBy(500) })
        assertEquals(r.text.length, r.editor.selStart)
        // Our own moves are not mistaken for the user's.
        assertEquals(0, r.moves)
    }

    @Test
    fun trackpadFallsBackWhenPositionIsUnknownOrTextIsRightToLeft() {
        // Position not given by the app: the editor is asked once.
        val asked = Rig("hello", knownSelection = false)
        assertTrue(asked.act { moveCursorBy(-1) })
        assertEquals(4, asked.editor.selStart)
        val unknown = Rig("hello", knownSelection = false)
        unknown.editor.extracts = false
        assertFalse(unknown.act { moveCursorBy(-1) })
        val arabic = Rig("مرحبا بك")
        assertFalse(arabic.act { moveCursorBy(-1) })
        val selection = Rig("hello")
        selection.select(1, 3)
        assertFalse(selection.act { moveCursorBy(1) })
    }

    // ------------------------------------------------------- late reports

    @Test
    fun fastTypingWithLateReportsKeepsEverythingInStep() {
        val r = Rig()
        r.lag = true
        r.type("hi there my teh", gapMs = 20)
        assertEquals("hi there my teh", r.text)
        assertEquals("teh", r.composer.composingText)
        r.inSync()
        assertEquals("teh", r.composer.composingText)
        r.type(" ")
        r.inSync()
        assertEquals("hi there my the ", r.text)
    }

    @Test
    fun lateReportsWithUnknownStartPosition() {
        val r = Rig(knownSelection = false)
        r.lag = true
        r.type("teh quick brown", gapMs = 20)
        r.editor.flush(3)
        r.type(" fox", gapMs = 20)
        assertEquals("the quick brown fox", r.text)
        r.inSync()
        assertEquals("fox", r.composer.composingText)
    }

    @Test
    fun undoStillWorksWhenReportsAreLate() {
        val r = Rig()
        r.lag = true
        r.type("teh ", gapMs = 20)
        r.backspace()
        assertEquals("teh ", r.text)
        r.inSync()
    }

    @Test
    fun editorThatDropsComposingTextStillGetsTheRightText() {
        val r = Rig()
        r.editor.keepsComposing = false
        r.type("hello world, this is fine ")
        assertEquals("hello world, this is fine ", r.text)
        assertFalse(r.composer.isComposing)
    }

    /**
     * Random typing, deleting and tapping against a plain model of the text. With
     * autocorrect off the text must always be exactly what the keys say, however
     * late the editor's reports arrive, and the composing word must match the
     * editor's once everything has been delivered.
     */
    @Test
    fun randomTypingMatchesAPlainModel() {
        for (seed in 0 until 1500) {
            val rnd = Random(seed)
            val r = Rig(autocorrect = false, knownSelection = seed % 5 != 0)
            r.lag = seed % 2 == 0
            r.editor.extracts = seed % 7 != 0
            val model = StringBuilder()
            var cursor = 0
            val log = StringBuilder()
            repeat(80) {
                val gap = if (r.lag) rnd.nextLong(10, 60) else 120L
                when (rnd.nextInt(21)) {
                    in 0..10 -> {
                        val c = "abcdehlot'"[rnd.nextInt(10)].toString()
                        log.append(c)
                        r.type(c, gap)
                        model.insert(cursor, c)
                        cursor++
                    }
                    in 11..13 -> {
                        log.append('_')
                        r.type(" ", gap, doublePeriod = false)
                        model.insert(cursor, ' ')
                        cursor++
                    }
                    14 -> {
                        val c = ",.@2-"[rnd.nextInt(5)].toString()
                        log.append(c)
                        r.type(c, gap)
                        model.insert(cursor, c)
                        cursor++
                    }
                    in 15..17 -> {
                        log.append('<')
                        r.backspace()
                        if (cursor > 0) {
                            model.deleteCharAt(cursor - 1)
                            cursor--
                        }
                    }
                    18 -> {
                        // A tap is slow next to the editor's reports: they have all arrived.
                        cursor = rnd.nextInt(model.length + 1)
                        log.append("[$cursor]")
                        r.tap(cursor)
                    }
                    19 -> {
                        // The space bar trackpad, the way the service drives it.
                        val dx = rnd.nextInt(-4, 5)
                        log.append("{$dx}")
                        r.clock += gap
                        r.act {
                            beforeOutsideAction()
                            if (dx != 0 && !moveCursorBy(dx)) {
                                r.editor.arrow(dx)
                                selectionUnknown()
                            }
                        }
                        cursor = (cursor + dx).coerceIn(0, model.length)
                    }
                    else -> {
                        log.append('~')
                        r.editor.flush(rnd.nextInt(4))
                    }
                }
                assertEquals("seed $seed after $log", model.toString(), r.text)
            }
            r.editor.flush()
            assertEquals("seed $seed cursor after $log", cursor, r.editor.selStart)
            // An editor that cannot say where its cursor is gets the right text, but the
            // word in progress may be dropped early; that is the only thing not checked.
            if (r.editor.extracts || seed % 5 != 0) {
                assertEquals("seed $seed composing after $log", r.editor.composingText, r.composer.composingText)
            }
        }
    }

    /** The same with an editor that never keeps composing text, reports arriving at once. */
    @Test
    fun randomTypingIntoAnEditorWithoutComposing() {
        for (seed in 0 until 100) {
            val rnd = Random(seed)
            val r = Rig(autocorrect = false)
            r.editor.keepsComposing = false
            val model = StringBuilder()
            repeat(60) {
                if (rnd.nextInt(6) == 0) {
                    r.backspace()
                    if (model.isNotEmpty()) model.deleteCharAt(model.length - 1)
                } else {
                    val c = "abc ,"[rnd.nextInt(5)]
                    r.type(c.toString(), doublePeriod = false)
                    model.append(c)
                }
                assertEquals("seed $seed", model.toString(), r.text)
            }
            assertNull(r.editor.connection.getSelectedText(0))
        }
    }
}
