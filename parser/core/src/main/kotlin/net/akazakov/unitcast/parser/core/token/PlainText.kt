package net.akazakov.unitcast.parser.core.token

import net.akazakov.unitcast.parser.core.LocaleData

private const val VARIANTS = "٪،、，．؟؛←"
private const val PLAIN = "%,,,.?;\u2192"
private const val ARABIC_DECIMAL = '٫'
private const val ARABIC_GROUP = '٬'
private const val ASCII_END = '\u0080'

private const val SPACES = " \u00a0\u2009\u202f"
private val spacedNumber = Regex("""(?<![\d.,])\d{1,3}(?:[$SPACES]\d{3})+(?![\d$SPACES]*\d)""")

/** Groups with an apostrophe. Between three digits it has no other meaning. */
private val apostrophes = Regex("""(?<![\d.,])\d{1,3}(?:['’]\d{3})+(?!\d)""")

/** Points can only separate groups of digits if there are two of them or decimals follow. */
private val dottedNumber = Regex("""(?<![\d.,])\d{1,3}(?:(?:\.\d{3})+(?=,\d)|(?:\.\d{3}){2,}(?![\d.]))""")
private val pointInNumber = Regex("""(?<![\d.])(\d+)\.(?=\d+(?![\d.]))""")

/** A point that cannot separate groups of digits. */
private val decimalPoint = Regex("""(?<![\d.,])(\d+)\.(?=\d{1,2}(?![\d.,]))""")

/**
 * The [text] with the digits and the marks between them that the tokenizer knows, whatever the script is. Every
 * character stays at its place.
 */
internal fun plainText(text: String, locale: LocaleData): String {
    val plain = if (text.all { it < ASCII_END }) text else text.map { plainCharacter(it, locale) }.joinToString("")
    val group = locale.groupSeparator
    // Where a point separates groups, a space is also common.
    val hasSpaces = group != null && (Character.isSpaceChar(group) || group == '.')
    val forms = if (hasSpaces) listOf(apostrophes, spacedNumber, dottedNumber) else listOf(apostrophes)
    val grouped = forms.fold(plain) { all, form -> form.replace(all) { it.value.withGroups(group ?: '\'') } }
    // Where the point has no other meaning in a number, it is also used for decimals.
    val point = when {
        locale.decimalSeparator == '.' -> null
        group == '.' -> decimalPoint
        else -> pointInNumber
    }
    return point?.replace(grouped) { it.groupValues[1] + locale.decimalSeparator } ?: grouped
}

private fun String.withGroups(separator: Char) = map { if (it.isDigit()) it else separator }.joinToString("")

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
