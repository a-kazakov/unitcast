package net.akazakov.unitcast.parser.core.print

import net.akazakov.unitcast.parser.core.LocaleData
import net.akazakov.unitcast.parser.core.language.FunctionName
import net.akazakov.unitcast.parser.core.language.LanguagePack
import net.akazakov.unitcast.parser.core.language.ZoneNames
import net.akazakov.unitcast.parser.core.tree.ConstantValue
import net.akazakov.unitcast.parser.core.tree.DateValue
import net.akazakov.unitcast.parser.core.tree.MathFunction
import net.akazakov.unitcast.parser.core.tree.Moment
import net.akazakov.unitcast.parser.core.tree.Node
import net.akazakov.unitcast.parser.core.tree.Notation
import net.akazakov.unitcast.parser.core.tree.NumberLiteral
import net.akazakov.unitcast.parser.core.tree.TimeOfDay
import java.math.BigDecimal
import java.time.LocalTime
import kotlin.math.abs

/** Longer numbers are written with an exponent. */
private const val MAX_PLAIN_DIGITS = 40

/** Writes the parts of a formula that depend on the [language]. */
internal class FormulaWords(private val language: LanguagePack) {
    private val functions = language.functions.reversed().associateBy { it.function }
    private val constants = language.constants.reversed().associate { it.constant to it.phrase }
    private val words = language.printed

    val percent: String get() = words.percent
    val timestamp: String get() = words.timestamp
    val numberBase: String get() = words.numberBase
    val day: String get() = words.day
    val zones: ZoneNames get() = language.zones

    /** A node that has no parts, without the name of its zone. */
    fun leaf(node: Node, locale: LocaleData): String = when (node) {
        is NumberLiteral -> (node.written ?: digits(node.value)).replace('.', locale.decimalSeparator)
        is ConstantValue -> constants.getValue(node.constant)
        is DateValue -> words.date(node.date)
        is TimeOfDay -> time(node.time, locale)
        is Moment -> with(node.dateTime) { words.moment(words.date(toLocalDate()), time(toLocalTime(), locale)) }
        else -> error("a node with parts: $node")
    }

    fun nameOf(notation: Notation): String = words.notation(notation)

    fun nameOf(function: MathFunction): FunctionName = functions.getValue(function)

    /** Like [leaf], but with groups of digits if the number is long and has no exponent. */
    fun grouped(number: NumberLiteral, locale: LocaleData): String = locale.grouped(leaf(number, locale))

    private fun digits(value: BigDecimal): String {
        val short = value.stripTrailingZeros()
        val exponent = -short.scale()
        val isPlain = short.precision() + abs(exponent) <= MAX_PLAIN_DIGITS || exponent == 0
        val mark = language.numberSyntax.exponentMarks.first()
        return if (isPlain) short.toPlainString() else "${short.unscaledValue()}$mark$exponent"
    }

    /** A time on the clock of the user; seconds only if there are any, and never a fraction of them. */
    private fun time(time: LocalTime, locale: LocaleData): String {
        val seconds = if (time.second == 0) "" else ":${twoDigits(time.second)}"
        val rest = ":${twoDigits(time.minute)}$seconds"
        val hour = (time.hour + HALF_DAY - 1) % HALF_DAY + 1
        return if (locale.is24Hour) {
            "${time.hour}$rest"
        } else {
            words.time("$hour$rest", time.hour < HALF_DAY)
        }
    }

    private fun twoDigits(number: Int): String = number.toString().padStart(2, '0')

    private companion object {
        const val HALF_DAY = 12
    }
}

/** 9999 is easy to read without groups. */
private const val GROUPED_DIGITS = 5
private const val GROUP_SIZE = 3
private val numberInName = Regex("""\d+(\.\d+)?""")

private fun LocaleData.grouped(number: String): String {
    val whole = number.takeWhile { it in '0'..'9' }
    val rest = number.drop(whole.length)
    val isPlain = whole.length >= GROUPED_DIGITS && rest.none { it.isLetter() }
    val separator = groupSeparator
    return if (separator == null || !isPlain) {
        number
    } else {
        whole.reversed().chunked(GROUP_SIZE).joinToString(separator.toString()).reversed() + rest
    }
}

/** The [name] of a unit with its numbers, such as its length, as the line writes them. */
public fun LocaleData.withNumbersOf(name: String, areGrouped: Boolean = true): String =
    name.replace(numberInName) { match ->
        val number = match.value.replace('.', decimalSeparator)
        if (areGrouped) grouped(number) else number
    }
