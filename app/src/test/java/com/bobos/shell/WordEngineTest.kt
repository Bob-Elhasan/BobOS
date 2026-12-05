package com.bobos.shell

import com.bobos.shell.keyboard.Language
import com.bobos.shell.keyboard.WordEngine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class WordEngineTest {
    private val en = Language.ENGLISH
    private val ar = Language.ARABIC

    /** An engine with the real dictionaries that ship in the app. */
    private fun engine(userFile: File? = null, saveDelayMs: Long = 4000): WordEngine {
        val e = WordEngine(userFile, saveDelayMs)
        e.load(en, asset("words_en.txt").inputStream())
        e.loadValid(asset("words_en_more.txt").inputStream())
        e.load(ar, asset("words_ar.txt").inputStream())
        return e
    }

    private fun asset(name: String): File =
        listOf(File("src/main/assets/$name"), File("app/src/main/assets/$name")).first { it.exists() }

    // ------------------------------------------------------------ dictionaries

    @Test
    fun dictionariesHaveTheExpectedShape() {
        val english = asset("words_en.txt").readLines().filter { it.isNotBlank() }
        val arabic = asset("words_ar.txt").readLines().filter { it.isNotBlank() }
        assertTrue("english size ${english.size}", english.size in 2500..4000)
        assertTrue("arabic size ${arabic.size}", arabic.size in 800..1800)
        assertEquals(english.size, english.toSet().size)
        assertEquals(arabic.size, arabic.toSet().size)
        assertEquals("the", english.first())
        assertTrue(english.all { w -> w == w.lowercase() && w.all { it in 'a'..'z' || it == '\'' } })
        assertTrue(arabic.all { w -> w.all { it in '\u0600'..'\u06FF' } })
        assertTrue(listOf("don't", "i'm", "it's").all { it in english })
    }

    // -------------------------------------------------------------- completion

    @Test
    fun completesByFrequency() {
        val e = engine()
        assertEquals("the", e.suggest("th", null, en).first())
        val hel = e.suggest("hel", null, en)
        assertTrue("$hel", "hello" in hel && "help" in hel)
        assertEquals(3, e.suggest("s", null, en).size)
        assertEquals(1, e.suggest("s", null, en, limit = 1).size)
    }

    @Test
    fun doesNotOfferTheWordAlreadyTyped() {
        val e = engine()
        assertFalse("the" in e.suggest("the", null, en))
        assertTrue(e.suggest("the", null, en).all { it.startsWith("the") })
    }

    @Test
    fun unknownPrefixGivesNoCompletions() {
        assertTrue(engine().suggest("zzzzqq", null, en).isEmpty())
    }

    @Test
    fun misspelledPrefixOffersNearMisses() {
        assertTrue("word" in engine().suggest("wprd", null, en))
    }

    @Test
    fun capitalsCarryOver() {
        val e = engine()
        assertEquals("Hello", e.suggest("Hel", null, en).first { it.equals("hello", ignoreCase = true) })
        assertEquals("HELLO", e.suggest("HEL", null, en).first { it.equals("hello", ignoreCase = true) })
        assertEquals("hello", e.suggest("hel", null, en).first { it.equals("hello", ignoreCase = true) })
        assertEquals("The", e.correction("Teh", null, en))
        assertEquals("THE", e.correction("TEH", null, en))
    }

    @Test
    fun wordsThatAreAlwaysCapitalized() {
        val e = engine()
        assertEquals("I", e.correction("i", null, en))
        assertEquals("I'm", e.correction("i'm", null, en))
        assertTrue("Monday" in e.suggest("mond", null, en))
        assertNull(e.correction("I", null, en))
    }

    @Test
    fun arabicCompletion() {
        val e = engine()
        val s = e.suggest("الح", null, ar)
        assertTrue("$s", s.isNotEmpty() && s.all { it.startsWith("الح") })
        assertTrue("$s", "الحمد" in s)
        assertTrue(e.suggest("th", null, ar).isEmpty())
        assertTrue(e.isKnown("شكرا"))
        // Vowel marks do not hide a known word.
        assertTrue(e.isKnown("ش\u064Fكرا"))
    }

    // -------------------------------------------------------------- correction

    @Test
    fun fixesCommonSlips() {
        val e = engine()
        assertEquals("the", e.correction("teh", null, en))
        assertEquals("word", e.correction("wprd", null, en))
        assertEquals("and", e.correction("adn", null, en))
        assertEquals("don't", e.correction("dont", null, en))
        assertEquals("because", e.correction("becuase", null, en))
        assertEquals("tomorrow", e.correction("tommorrow", null, en))
        assertEquals("tomorrow", e.correction("tomorow", null, en))
        assertEquals("that's", e.correction("thats", null, en))
        assertEquals("I'm", e.correction("im", null, en))
        assertEquals("until", e.correction("untill", null, en))
        assertEquals("occurred", e.correction("occured", null, en))
        assertEquals("separate", e.correction("seperate", null, en))
    }

    @Test
    fun leavesKnownShortAndOddWordsAlone() {
        val e = engine()
        for (w in listOf("the", "word", "hello", "don't", "tomorrow")) assertNull(w, e.correction(w, null, en))
        // Too short to be sure.
        assertNull(e.correction("te", null, en))
        assertNull(e.correction("x", null, en))
        // Nothing close.
        assertNull(e.correction("qzxv", null, en))
        // Digits are never touched.
        assertNull(e.correction("teh2", null, en))
        // Regular forms of known words are left alone even when not listed.
        assertNull(e.correction("tables", null, en))
        assertNull(e.correction("keyboards", null, en))
        // Real words that are not common enough to offer are still left alone.
        for (w in listOf("git", "mac", "ward", "kite", "json", "ahmed", "uber")) assertNull(w, e.correction(w, null, en))
        assertTrue(e.suggest("kotl", null, en).isEmpty())
    }

    @Test
    fun doesNotGuessBetweenEquallyLikelyWords() {
        // "bxt" could be but, bit, bet, bat: no clear winner.
        assertNull(engine().correction("bxt", null, en))
    }

    @Test
    fun arabicCorrectionIsCareful() {
        val e = engine()
        // Missing hamza on a very common word.
        assertEquals("أكثر", e.correction("اكثر", null, ar))
        // A known word and a regular form of one stay as typed.
        assertNull(e.correction("كتاب", null, ar))
        assertNull(e.correction("والكتاب", null, ar))
        assertNull(e.correction("كتابها", null, ar))
    }

    // ---------------------------------------------------------------- learning

    @Test
    fun learningChangesTheRanking() {
        val e = engine()
        assertFalse(e.suggest("th", null, en).first() == "thursday")
        repeat(12) { e.learn("thursday", null) }
        assertEquals("Thursday", e.suggest("th", null, en).first())
    }

    @Test
    fun newWordsNeedThreeUsesBeforeTheyCount() {
        val e = engine()
        assertFalse(e.isKnown("bobos"))
        repeat(2) { e.learn("bobos", null) }
        assertFalse(e.isKnown("bobos"))
        assertTrue(e.suggest("bob", null, en).none { it == "bobos" })
        e.learn("bobos", null)
        assertTrue(e.isKnown("bobos"))
        assertTrue("bobos" in e.suggest("bob", null, en))
    }

    @Test
    fun keptWordIsNotCorrectedAgain() {
        val e = engine()
        assertEquals("the", e.correction("teh", null, en))
        e.keep("teh")
        assertTrue(e.isKnown("teh"))
        assertNull(e.correction("teh", null, en))
    }

    @Test
    fun neverLearnsDigitsOrSymbols() {
        val e = engine()
        repeat(3) { e.learn("pass123", null); e.learn("a@b", null); e.learn("x_y", null) }
        assertFalse(e.isKnown("pass123"))
        assertFalse(e.isKnown("a@b"))
        assertFalse(e.isKnown("x_y"))
        assertTrue(e.suggest("pass1", null, en).isEmpty())
    }

    @Test
    fun namesKeepTheirCapital() {
        val e = engine()
        repeat(3) { e.learn("Kareem", "hi") }
        assertTrue("Kareem" in e.suggest("kar", null, en))
        // A capital that only came from the start of a sentence is not kept.
        repeat(3) { e.learn("Zzword", null, sentenceStart = true) }
        assertTrue("zzword" in e.suggest("zzw", null, en))
    }

    @Test
    fun unlearnTakesBackOneUse() {
        val e = engine()
        repeat(3) { e.learn("bobos", "my") }
        assertTrue(e.isKnown("bobos"))
        e.unlearn("bobos", "my")
        assertFalse(e.isKnown("bobos"))
    }

    // ----------------------------------------------------------------- bigrams

    @Test
    fun predictsTheNextWord() {
        val e = engine()
        assertTrue(e.suggest("", null, en).isEmpty())
        repeat(3) { e.learn("keyboard", "bob") }
        e.learn("os", "bob")
        assertEquals(listOf("keyboard", "os"), e.suggest("", "bob", en))
        assertEquals(listOf("keyboard", "os"), e.suggest("", "Bob", en))
        // Arabic and English do not mix.
        assertTrue(e.suggest("", "bob", ar).isEmpty())
    }

    @Test
    fun builtInPairsWorkBeforeAnythingIsLearned() {
        val e = engine()
        assertEquals("you", e.suggest("", "thank", en).first())
        assertEquals("الله", e.suggest("", "شاء", ar).first())
    }

    @Test
    fun previousWordLiftsACompletion() {
        val e = engine()
        val before = e.suggest("k", "bob", en)
        assertFalse("$before", before.first() == "keyboard")
        repeat(4) { e.learn("keyboard", "bob") }
        assertEquals("keyboard", e.suggest("k", "bob", en).first())
    }

    // ------------------------------------------------------------- persistence

    @Test
    fun savesAndLoadsLearnedWords() {
        val file = File.createTempFile("bobwords", ".txt")
        try {
            val a = engine(file, saveDelayMs = 60_000)
            repeat(3) { a.learn("bobos", "my") }
            a.flush()
            assertTrue(file.length() > 0)

            val b = engine(file)
            b.loadUser()
            assertTrue(b.isKnown("bobos"))
            assertEquals("bobos", b.suggest("", "my", en).first())

            b.forget()
            assertFalse(b.isKnown("bobos"))
            assertFalse(file.exists())
            val c = engine(file)
            c.loadUser()
            assertFalse(c.isKnown("bobos"))
        } finally {
            file.delete()
        }
    }

    @Test
    fun learnedWordsAreCapped() {
        val e = engine()
        // Letters only: aaaa, aaab, ... well over the cap.
        var n = 0
        outer@ for (a in 'a'..'z') for (b in 'a'..'z') for (c in 'a'..'z') {
            e.learn("qq$a$b$c", null)
            if (++n > WordEngine.MAX_WORDS + 500) break@outer
        }
        repeat(3) { e.learn("survivor", null) }
        assertTrue(e.isKnown("survivor"))
        // Words typed once are the first to go; nothing breaks.
        assertTrue(e.suggest("qq", null, en).isEmpty())
    }
}
