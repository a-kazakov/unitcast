package net.akazakov.unitcast.parser.core.token

import java.lang.Character.UnicodeScript
import java.text.Normalizer

private const val SIGN_VARIANTS = "\u2212\u2013\u2010\u2011\u00d7\u00b7\u22c5\u00f7\u2215\u2044\u2192"
private const val SIGNS = "----***///\u2192"

/** Writes letters and signs that have several encodings in a single way. */
internal fun normalized(text: String): String {
    val plain = Normalizer.normalize(text, Normalizer.Form.NFKC)
    return plain.map(::plainSign).joinToString("")
}

/** The usual sign among those that are written for this one. */
internal fun plainSign(char: Char): Char = when (val index = SIGN_VARIANTS.indexOf(char)) {
    -1 -> char
    else -> SIGNS[index]
}

/** The form in which phrases of the catalog and of the language pack are looked up; its case is kept. */
internal fun phraseKey(phrase: String): String =
    if (isKey(phrase)) phrase else normalized(phrase).trim().split(whitespace).joinToString(" ")

/** Most phrases are plain ASCII, which has one form. A catalog has thousands of them, and the user waits for it. */
private fun isKey(phrase: String): Boolean = phrase.indices.all { index ->
    phrase[index] in '!'..'~' ||
        (phrase[index] == ' ' && index in 1..<phrase.lastIndex && phrase[index - 1] != ' ')
}

/**
 * The form in which a [key] is compared: in lower case, and without accents and other marks that are often left out. In
 * a short word they make a difference, as in the sign of a unit.
 */
internal fun foldedKey(key: String): String {
    val lower = key.lowercase()
    return if (lower.all { it < FIRST_VARIANT }) lower else fold(lower)
}

private fun fold(text: String): String {
    val isShort = text.length < MIN_FOLDED
    val plain = if (isShort || text.none { it in accented }) text else Normalizer.normalize(text, Normalizer.Form.NFD)
    return buildString(plain.length) {
        for (char in plain) {
            val index = LETTER_VARIANTS.indexOf(char)
            when {
                index >= 0 -> append(LETTERS[index])
                char == DOT_ABOVE || isJoiner(char.code) || (!isShort && isIgnored(char)) -> Unit
                else -> append(char)
            }
        }
    }
}

/** Whether the character only says how the letters next to it are joined. It is often left out. */
internal fun isJoiner(code: Int): Boolean = code in 0x200c..0x200d

private const val FIRST_VARIANT = '\u00c0'
private const val DOT_ABOVE = '\u0307'
private const val MIN_FOLDED = 3
private val accented = '\u00c0'..'\u04ff'

private const val ARABIC_STRETCH = '\u0640'
private val scriptsWithOptionalMarks = setOf(UnicodeScript.INHERITED, UnicodeScript.ARABIC, UnicodeScript.HEBREW)

/** Accents, and the vowels that Arabic and Hebrew texts for adults do not have. */
private fun isIgnored(char: Char): Boolean = char == ARABIC_STRETCH ||
    (char.category == CharCategory.NON_SPACING_MARK && UnicodeScript.of(char.code) in scriptsWithOptionalMarks)

/** Letters that are often written for each other, the dotless i among them, and apostrophes. */
private const val LETTER_VARIANTS = "ıأإآٱىةیک’‘ʼʻ`"
private const val LETTERS = "iاااايهيك'''''"

private val whitespace = Regex("""\s+""")
