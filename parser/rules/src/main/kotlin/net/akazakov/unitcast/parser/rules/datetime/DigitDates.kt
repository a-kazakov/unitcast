package net.akazakov.unitcast.parser.rules.datetime

import net.akazakov.unitcast.parser.core.DateOrder
import net.akazakov.unitcast.parser.core.rule.LiteralScope
import net.akazakov.unitcast.parser.core.token.Token
import java.time.LocalDate
import java.time.YearMonth

internal const val YEAR_DIGITS = 4
private const val MONTHS = 12
private val shortNumber = 1..2

/**
 * Three numbers with one sign between them: dots, slashes in the order of the locale, or hyphens after the year or, in
 * the order of the locale, before it. With hyphens the day and the month have two digits each, unless the day goes
 * first in the locale: there `5-1-2027` is a date, and otherwise a subtraction. A dot can also follow the last number.
 */
internal fun LiteralScope.digitDateAt(index: Int): DateMatch? {
    val parts = listOf(index, index + 2, index + 4).map { token(it) as? Token.Number }
    val isTight = (index + 1..index + 4).none { token(it).spaceBefore }
    val sign = listOf(index + 1, index + 3).map { (token(it) as? Token.Symbol)?.text }.distinct().singleOrNull()
    val lengths = parts.map { if (it?.isPlainInteger == true) it.text.length else 0 }
    val order = orderOf(parts.first()?.value?.toInt() ?: 0, lengths, sign)
    val isUsual = dateOrder == DateOrder.DayFirst && order == DateOrder.DayFirst
    return if (isTight && isDate(sign, order, lengths, if (sign == "-" && !isUsual) 2..2 else shortNumber)) {
        val date = dateOf(order, parts.map { checkNotNull(it).text.toInt() })
        val end = if (sign == "." && isTight(index + 5, ".")) index + 6 else index + 5
        DateMatch(end, date, isIso = sign == "-" && order == DateOrder.YearFirst)
    } else {
        null
    }
}

/** How many tokens a day and a month with a dot after each of them are. */
internal const val DOTTED_DAY = 4

/** The numbers of a day and a month with a dot after each of them. */
internal fun LiteralScope.dottedDayAt(index: Int): Pair<Int, Int>? {
    val areDots = dateOrder == DateOrder.DayFirst && isTight(index + 1, ".") && isTight(index + DOTTED_DAY - 1, ".")
    val day = numberAt(index, shortNumber)?.takeIf { areDots }
    return day?.let { numberAt(index + 2, shortNumber)?.let { month -> day to month } }
}

private fun LiteralScope.orderOf(first: Int, lengths: List<Int>, sign: String?): DateOrder = when {
    sign == "/" -> dateOrder
    lengths[0] == YEAR_DIGITS -> DateOrder.YearFirst
    sign == "-" && dateOrder == DateOrder.MonthFirst && first <= MONTHS -> DateOrder.MonthFirst
    else -> DateOrder.DayFirst
}

private fun isDate(sign: String?, order: DateOrder, lengths: List<Int>, short: IntRange): Boolean {
    val (year, others) = if (order == DateOrder.YearFirst) {
        lengths.first() to lengths.drop(1)
    } else {
        lengths.last() to lengths.dropLast(1)
    }
    return year == YEAR_DIGITS && others.all { it in short } && sign in setOf(".", "/", "-")
}

private fun dateOf(order: DateOrder, numbers: List<Int>): LocalDate? {
    val (first, middle, last) = numbers
    return when (order) {
        DateOrder.YearFirst -> dateOrNull(year = first, month = middle, day = last)
        DateOrder.MonthFirst -> dateOrNull(year = last, month = first, day = middle)
        DateOrder.DayFirst -> dateOrNull(year = last, month = middle, day = first)
    }
}

/** `null` if there is no such day. */
internal fun dateOrNull(year: Int, month: Int, day: Int): LocalDate? =
    if (month in 1..MONTHS && day in 1..YearMonth.of(year, month).lengthOfMonth()) {
        LocalDate.of(year, month, day)
    } else {
        null
    }
