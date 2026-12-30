package net.akazakov.unitcast.parser.core.print

import net.akazakov.unitcast.parser.core.LocaleData
import net.akazakov.unitcast.parser.core.language.LanguagePack
import net.akazakov.unitcast.parser.core.tree.ConstantValue
import net.akazakov.unitcast.parser.core.tree.DateValue
import net.akazakov.unitcast.parser.core.tree.MathFunction
import net.akazakov.unitcast.parser.core.tree.Moment
import net.akazakov.unitcast.parser.core.tree.Node
import net.akazakov.unitcast.parser.core.tree.NumberLiteral
import net.akazakov.unitcast.parser.core.tree.TimeOfDay
import java.math.BigDecimal
import java.time.LocalDate
import java.time.LocalTime
import kotlin.math.abs

/** Longer numbers are written with an exponent. */
private const val MAX_PLAIN_DIGITS = 40

/** Writes the parts of a formula that depend on the [language]. */
internal class FormulaWords(private val language: LanguagePack) {
    private val functions = language.functions.reversed().associate { it.function to it.phrase }
    private val constants = language.constants.reversed().associate { it.constant to it.phrase }
    private val words = language.printed

    val percent: String get() = words.percent
    val timestamp: String get() = words.timestamp
    val numberBase: String get() = words.numberBase

    /** A node that has no parts. */
    fun leaf(node: Node, locale: LocaleData): String = when (node) {
        is NumberLiteral -> number(node, locale)

        is ConstantValue -> constants.getValue(node.constant)

        is DateValue -> date(node.date)

        is TimeOfDay -> listOfNotNull(time(node.time, locale), node.zone?.name).joinToString(" ")

        is Moment -> {
            val time = time(node.dateTime.toLocalTime(), locale)
            "${date(node.dateTime.toLocalDate())}, $time ${node.zone.name}"
        }

        else -> error("a node with parts: $node")
    }

    fun nameOf(function: MathFunction): String = functions.getValue(function)

    private fun number(literal: NumberLiteral, locale: LocaleData): String =
        (literal.written ?: digits(literal.value)).replace('.', locale.decimalSeparator)

    private fun digits(value: BigDecimal): String {
        val short = value.stripTrailingZeros()
        val exponent = -short.scale()
        val isPlain = short.precision() + abs(exponent) <= MAX_PLAIN_DIGITS || exponent == 0
        val mark = language.numberSyntax.exponentMarks.first()
        return if (isPlain) short.toPlainString() else "${short.unscaledValue()}$mark$exponent"
    }

    private fun date(date: LocalDate): String {
        val year = date.year.toString().padStart(YEAR_DIGITS, '0')
        return "${words.months[date.monthValue - 1]} ${date.dayOfMonth}, $year"
    }

    /** A time on a clock with twelve hours; seconds only if there are any. */
    private fun time(time: LocalTime, locale: LocaleData): String {
        val hour = (time.hour + HALF_DAY - 1) % HALF_DAY + 1
        val half = if (time.hour < HALF_DAY) words.beforeNoon else words.afterNoon
        val seconds = if (time.second == 0 && time.nano == 0) "" else ":${twoDigits(time.second)}"
        val fraction = if (time.nano == 0) "" else time.nano.toString().padStart(NANO_DIGITS, '0').trimEnd('0')
        val separator = if (time.nano == 0) "" else locale.decimalSeparator.toString()
        return "$hour:${twoDigits(time.minute)}$seconds$separator$fraction $half"
    }

    private fun twoDigits(number: Int): String = number.toString().padStart(2, '0')

    private companion object {
        const val HALF_DAY = 12
        const val YEAR_DIGITS = 4
        const val NANO_DIGITS = 9
    }
}
