package net.akazakov.unitcast.parser.core.token

import net.akazakov.unitcast.parser.core.LocaleData

private const val VARIANTS = "٪،、，．؟؛←"
private const val PLAIN = "%,,,.?;\u2192"
private const val ARABIC_DECIMAL = '٫'
private const val ARABIC_GROUP = '٬'
private const val ASCII_END = '\u0080'

private const val SPACES = " \u00a0\u2009\u202f"
private val spacedNumber = Regex("""(?<![\d.,])\d{1,3}(?:[$SPACES]\d{3})+(?![\d$SPACES]*\d)""")
private val pointInNumber = Regex("""(?<![\d.])(\d+)\.(?=\d+(?![\d.]))""")

/**
 * The [text] with the digits and the marks between them that the tokenizer knows, whatever the script is. Every
 * character stays at its place.
 */
internal fun plainText(text: String, locale: LocaleData): String {
    val plain = if (text.all { it < ASCII_END }) text else text.map { plainCharacter(it, locale) }.joinToString("")
    val group = locale.groupSeparator
    val hasSpaces = group != null && Character.isSpaceChar(group)
    val grouped = if (hasSpaces) spacedNumber.replace(plain) { it.value.withGroups(group) } else plain
    // Where the point has no other meaning in a number, it is also used for decimals.
    val isPointFree = locale.decimalSeparator != '.' && group != '.'
    return if (isPointFree) pointInNumber.replace(grouped) { it.groupValues[1] + locale.decimalSeparator } else grouped
}

private fun String.withGroups(separator: Char) = map { if (it in SPACES) separator else it }.joinToString("")

private fun plainCharacter(char: Char, locale: LocaleData): Char {
    val variant = VARIANTS.indexOf(char)
    return when {
        char < ASCII_END -> char
        variant >= 0 -> PLAIN[variant]
        char == ARABIC_DECIMAL -> locale.decimalSeparator
        char == ARABIC_GROUP -> locale.groupSeparator ?: char
        Character.getType(char) == Character.DECIMAL_DIGIT_NUMBER.toInt() -> '0' + Character.digit(char, 10)
        else -> char
    }
}
