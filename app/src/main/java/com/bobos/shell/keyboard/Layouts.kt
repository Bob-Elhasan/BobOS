package com.bobos.shell.keyboard

/**
 * Bob Keyboard layouts.
 *
 * The on-screen keyboard mirrors a laptop keyboard (the Smart Magnetic Keyboard
 * TGR-KB11 is a standard QWERTY laptop layout). Every character key is identified
 * by its US QWERTY base character. A [Language] maps that base character to what
 * it types, so the on-screen keys and the physical keys share one mapping.
 */

enum class Special {
    SHIFT, CAPS, BACKSPACE, ENTER, TAB, ESC, CTRL, ALT, LANG, SPACE,
    LEFT, RIGHT, UP, DOWN, HIDE, EMOJI,
}

sealed class Key(open val width: Float) {
    /** A character key, identified by its US QWERTY base character. */
    data class Glyph(val base: Char, override val width: Float = 1f) : Key(width)

    data class Action(val special: Special, override val width: Float = 1f) : Key(width)
}

object PcLayout {
    private fun chars(s: String) = s.map { Key.Glyph(it) }

    /** Rows are 14.6 units wide, like a laptop keyboard. */
    val rows: List<List<Key>> = listOf(
        chars("`1234567890-=") + Key.Action(Special.BACKSPACE, 1.6f),
        listOf(Key.Action(Special.TAB, 1.5f)) + chars("qwertyuiop[]") + Key.Glyph('\\', 1.1f),
        listOf(Key.Action(Special.CAPS, 1.8f)) + chars("asdfghjkl;'") + Key.Action(Special.ENTER, 1.8f),
        listOf(Key.Action(Special.SHIFT, 2.2f)) + chars("zxcvbnm,./") +
            Key.Action(Special.SHIFT, 1.4f) + Key.Action(Special.UP),
        listOf(
            Key.Action(Special.ESC, 1.2f),
            Key.Action(Special.CTRL, 1.2f),
            Key.Action(Special.ALT, 1.2f),
            Key.Action(Special.LANG, 1.2f),
            Key.Action(Special.SPACE, 5.6f),
            Key.Action(Special.HIDE, 1.2f),
            Key.Action(Special.LEFT),
            Key.Action(Special.DOWN),
            Key.Action(Special.RIGHT),
        ),
    )
}

/** iPad full-size layout: the default. */
object IpadLayout {
    private fun chars(s: String) = s.map { Key.Glyph(it) }

    val rows: List<List<Key>> = listOf(
        chars("`1234567890-=") + Key.Action(Special.BACKSPACE, 1.6f),
        listOf(Key.Action(Special.TAB, 1.5f)) + chars("qwertyuiop[]") + Key.Glyph('\\', 1.1f),
        listOf(Key.Action(Special.CAPS, 1.8f)) + chars("asdfghjkl;'") + Key.Action(Special.ENTER, 1.8f),
        listOf(Key.Action(Special.SHIFT, 2.3f)) + chars("zxcvbnm,./") + Key.Action(Special.SHIFT, 2.3f),
        listOf(
            Key.Action(Special.LANG, 1.3f),
            Key.Action(Special.EMOJI, 1.3f),
            Key.Action(Special.SPACE, 8.7f),
            Key.Action(Special.LEFT),
            Key.Action(Special.RIGHT),
            Key.Action(Special.HIDE, 1.3f),
        ),
    )
}

/** US shifted symbols, used by every language for the number row. */
private val usShift: Map<Char, String> = mapOf(
    '`' to "~", '1' to "!", '2' to "@", '3' to "#", '4' to "$", '5' to "%", '6' to "^",
    '7' to "&", '8' to "*", '9' to "(", '0' to ")", '-' to "_", '=' to "+",
    '[' to "{", ']' to "}", '\\' to "|", ';' to ":", '\'' to "\"", ',' to "<", '.' to ">", '/' to "?",
)

enum class Language(val tag: String, val shortLabel: String, val displayName: String) {
    ENGLISH("en-US", "EN", "English"),
    ARABIC("ar", "ع", "العربية"),
    ;

    /** What the key types. Returns null if the key types nothing in this language. */
    fun output(base: Char, shifted: Boolean): String? = when (this) {
        ENGLISH -> englishOutput(base, shifted)
        ARABIC -> (if (shifted) arabicShift[base] else arabic[base]) ?: englishOutput(base, shifted)
    }

    fun next(): Language = entries[(ordinal + 1) % entries.size]

    fun handles(base: Char): Boolean = when (this) {
        ENGLISH -> false
        ARABIC -> arabic.containsKey(base) || arabicShift.containsKey(base)
    }

    companion object {
        fun fromTag(tag: String?): Language = entries.firstOrNull { it.tag == tag } ?: ENGLISH
    }
}

private fun englishOutput(base: Char, shifted: Boolean): String =
    if (!shifted) base.toString()
    else if (base.isLetter()) base.uppercaseChar().toString()
    else usShift[base] ?: base.toString()

/** Standard Arabic (101) layout, unshifted. */
private val arabic: Map<Char, String> = mapOf(
    '`' to "ذ",
    'q' to "ض", 'w' to "ص", 'e' to "ث", 'r' to "ق", 't' to "ف", 'y' to "غ", 'u' to "ع",
    'i' to "ه", 'o' to "خ", 'p' to "ح", '[' to "ج", ']' to "د",
    'a' to "ش", 's' to "س", 'd' to "ي", 'f' to "ب", 'g' to "ل", 'h' to "ا", 'j' to "ت",
    'k' to "ن", 'l' to "م", ';' to "ك", '\'' to "ط",
    'z' to "ئ", 'x' to "ء", 'c' to "ؤ", 'v' to "ر", 'b' to "لا", 'n' to "ى", 'm' to "ة",
    ',' to "و", '.' to "ز", '/' to "ظ",
)

/** Standard Arabic (101) layout, shifted. */
private val arabicShift: Map<Char, String> = mapOf(
    '`' to "ّ",
    'q' to "َ", 'w' to "ً", 'e' to "ُ", 'r' to "ٌ", 't' to "لإ", 'y' to "إ",
    'u' to "‘", 'i' to "÷", 'o' to "×", 'p' to "؛", '[' to "<", ']' to ">",
    'a' to "ِ", 's' to "ٍ", 'd' to "]", 'f' to "[", 'g' to "لأ", 'h' to "أ", 'j' to "ـ",
    'k' to "،", 'l' to "/", ';' to ":", '\'' to "\"",
    'z' to "~", 'x' to "ْ", 'c' to "}", 'v' to "{", 'b' to "لآ", 'n' to "آ", 'm' to "’",
    ',' to ",", '.' to ".", '/' to "؟",
)

/** Combining marks are shown on a dotted circle so they are visible on a key cap. */
fun capLabel(text: String): String =
    if (text.length == 1 && Character.getType(text[0]) == Character.NON_SPACING_MARK.toInt()) "◌$text" else text
