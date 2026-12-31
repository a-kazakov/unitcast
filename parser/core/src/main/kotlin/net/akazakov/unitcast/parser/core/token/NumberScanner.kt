package net.akazakov.unitcast.parser.core.token

import net.akazakov.unitcast.parser.core.LocaleData
import net.akazakov.unitcast.parser.core.Span
import net.akazakov.unitcast.parser.core.language.NumberSyntax
import java.math.BigDecimal

private const val MAX_EXPONENT = 100_000
private const val MAX_RADIX = 36
private const val EXPONENT_DIGITS = 6

/** Separates the arguments of a function in every language, unless it is the decimal separator. */
internal const val ARGUMENT_SEPARATOR = ','

/** Reads one number that starts with a digit or with a decimal separator. */
internal class NumberScanner(
    private val text: String,
    private val locale: LocaleData,
    private val syntax: NumberSyntax,
) {
    /** A number, or the characters that look like one but have no value. */
    class Result(
        val end: Int,
        /** `null` if the digits cannot be read. */
        val value: BigDecimal?,
        val digits: String,
        val isPlainInteger: Boolean,
    )

    fun startsAt(index: Int): Boolean =
        isDigit(index) || (text.getOrNull(index) == locale.decimalSeparator && isDigit(index + 1))

    /** [grouping] is `false` where the group separator separates arguments instead. */
    fun scan(start: Int, grouping: Boolean): Result = scanRadix(start) ?: scanDecimal(start, grouping)

    private fun scanRadix(start: Int): Result? {
        val prefix = text.getOrNull(start + 1)?.lowercaseChar()
        val radix = syntax.radixPrefixes[prefix]?.takeIf { text[start] == '0' } ?: return null
        val end = endOf(start + 2) { it.isLetterOrDigit() }
        val digits = text.substring(start + 2, end)
        val isValid = digits.isNotEmpty() && digits.all { it.isAscii() && it.digitToIntOrNull(MAX_RADIX) in 0..<radix }
        val value = if (isValid) digits.toBigInteger(radix).toBigDecimal() else null
        return Result(end, value, "0$prefix$digits", isPlainInteger = false)
    }

    private fun scanDecimal(start: Int, grouping: Boolean): Result {
        val group = locale.groupSeparator?.takeIf { grouping || it != ARGUMENT_SEPARATOR }
        val end = mantissaEnd(start, group)
        val mantissa = text.substring(start, end)
        val exponent = exponentAt(end)
        val plain = mantissa.filter { it != group }.replace(locale.decimalSeparator, '.')
        val digits = plain + exponent
        val isTooLarge = exponent.trimStart { !it.isDigit() }.trimStart('0').length > EXPONENT_DIGITS
        val value = if (isTooLarge || !isWellFormed(mantissa, group)) null else digits.toBigDecimal()
        return Result(
            end = end + exponent.length,
            value = value?.takeIf { it.scale() in -MAX_EXPONENT..MAX_EXPONENT },
            digits = digits,
            isPlainInteger = digits.all { it.isDigit() },
        )
    }

    /** Digits with separators between them, and a decimal separator after them if nothing else follows it. */
    private fun mantissaEnd(start: Int, group: Char?): Int {
        var end = start
        while (true) {
            val next = endOf(end) { it == locale.decimalSeparator || it == group }
            if (!isDigit(next)) break
            end = endOf(next) { it.isAsciiDigit() }
        }
        val follower = text.getOrNull(end + 1)
        val isDecimalLast =
            text.getOrNull(end) == locale.decimalSeparator && locale.decimalSeparator != ARGUMENT_SEPARATOR
        val isOpen = follower != null && (follower.isLetterOrDigit() || follower == locale.decimalSeparator)
        return if (isDecimalLast && !isOpen) end + 1 else end
    }

    private fun isWellFormed(mantissa: String, group: Char?): Boolean {
        val whole = mantissa.substringBefore(locale.decimalSeparator)
        val decimals = mantissa.substringAfter(locale.decimalSeparator, "")
        val groups = if (group == null) listOf(whole) else whole.split(group)
        val lengths = groups.map { it.length }
        val isGrouped = lengths.last() == GROUP_SIZE && lengths.drop(1).dropLast(1).distinct().let { inner ->
            (lengths.first() in 1..GROUP_SIZE && inner.all { it == GROUP_SIZE }) ||
                (locale.hasPairs && lengths.first() in 1..PAIR_SIZE && inner == listOf(PAIR_SIZE))
        }
        return (groups.size == 1 || isGrouped) && decimals.all { it.isAsciiDigit() }
    }

    /** The exponent with its mark and sign, or nothing if no digits follow the mark. */
    private fun exponentAt(index: Int): String {
        if (text.getOrNull(index) !in syntax.exponentMarks) return ""
        val hasSign = text.getOrNull(index + 1).let { it == '+' || it == '-' }
        val digits = index + if (hasSign) 2 else 1
        val end = endOf(digits) { it.isAsciiDigit() }
        return if (end == digits) "" else text.substring(index, end)
    }

    private fun isDigit(index: Int): Boolean = text.getOrNull(index)?.isAsciiDigit() == true

    private inline fun endOf(start: Int, accepts: (Char) -> Boolean): Int {
        var end = start
        while (end < text.length && accepts(text[end])) end++
        return end
    }

    private companion object {
        const val GROUP_SIZE = 3
        const val PAIR_SIZE = 2
        const val LAST_ASCII = '\u007f'

        fun Char.isAscii(): Boolean = this <= LAST_ASCII

        fun Char.isAsciiDigit(): Boolean = this in '0'..'9'
    }
}
