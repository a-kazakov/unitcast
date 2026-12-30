package net.akazakov.unitcast.parser.rules.datetime

import net.akazakov.unitcast.parser.core.DateOrder
import net.akazakov.unitcast.parser.core.rule.LiteralScope
import net.akazakov.unitcast.parser.core.rule.WordMatch
import net.akazakov.unitcast.parser.core.token.Token
import java.time.LocalDate
import java.time.YearMonth

/** A date up to the token [end]. */
internal class DateMatch(
    val end: Int,
    /** `null` if there is no such day. */
    val date: LocalDate?,
    /** Whether it is written as year, month and day with hyphens. */
    val isIso: Boolean = false,
)

/** Reads dates: with digits, with the name of a month, and relative to the current day. */
internal class DateReader(private val scope: LiteralScope) {
    private val today: LocalDate = scope.context.now.toLocalDate()

    fun read(index: Int): DateMatch? =
        readDigits(index) ?: readNamedMonth(index) ?: readRelativeDay(index) ?: readWeekday(index)

    private fun readDigits(index: Int): DateMatch? {
        val parts = listOf(index, index + 2, index + 4).map { scope.token(it) as? Token.Number }
        val isTight = (index + 1..index + 4).none { scope.token(it).spaceBefore }
        val signs =
            listOf(index + 1, index + 3).map { (scope.token(it) as? Token.Symbol)?.text }.distinct().singleOrNull()
        val order = if (signs == "-") DateOrder.YearFirst else scope.dateOrder
        val lengths = parts.map { if (it?.isPlainInteger == true) it.text.length else 0 }
        val isDate = when {
            !isTight -> false

            signs == "-" -> lengths == listOf(YEAR_DIGITS, 2, 2)

            signs == "/" && order == DateOrder.YearFirst -> lengths[0] == YEAR_DIGITS &&
                lengths.drop(1).all { it in 1..2 }

            signs == "/" -> lengths[2] == YEAR_DIGITS && lengths.take(2).all { it in 1..2 }

            else -> false
        }
        return if (isDate) {
            val (first, middle, last) = parts.map { checkNotNull(it).text.toInt() }
            DateMatch(index + 5, dateOf(order, first, middle, last), isIso = signs == "-")
        } else {
            null
        }
    }

    private fun dateOf(order: DateOrder, first: Int, middle: Int, last: Int): LocalDate? = when (order) {
        DateOrder.YearFirst -> dateOrNull(year = first, month = middle, day = last)
        DateOrder.MonthFirst -> dateOrNull(year = last, month = first, day = middle)
        DateOrder.DayFirst -> dateOrNull(year = last, month = middle, day = first)
    }

    /** The name of a month and a day in either order, and possibly a year. */
    private fun readNamedMonth(index: Int): DateMatch? {
        val firstDay = dayAt(index)
        return if (firstDay == null) {
            val month = scope.monthAt(index)
            val day = dayAt(index + 1)
            if (month == null || day == null) null else withYear(day.end, month, day.value)
        } else {
            val position = scope.roleAt(firstDay.end, DateTimeRule.of)?.end ?: firstDay.end
            scope.monthAt(position)?.let { withYear(position + 1, it, firstDay.value) }
        }
    }

    /** A number of a day, possibly with the ending of an ordinal. */
    private fun dayAt(index: Int): WordMatch<Int>? = scope.numberAt(index, 1..2)?.let { day ->
        val ending = scope.roleAt(index + 1, DateTimeRule.ordinal)?.takeIf { !scope.token(index + 1).spaceBefore }
        WordMatch(ending?.end ?: (index + 1), day)
    }

    private fun withYear(end: Int, month: Int, day: Int): DateMatch {
        val comma = scope.token(end).let { it is Token.Symbol && it.text == "," }
        val position = if (comma) end + 1 else end
        val year = scope.numberAt(position, YEAR_DIGITS..YEAR_DIGITS)
        return if (year != null && scope.token(position).spaceBefore) {
            DateMatch(position + 1, dateOrNull(year, month, day))
        } else {
            DateMatch(end, nextOccurrence(month, day))
        }
    }

    /** The first day with this name from today on. Some days do not exist every year. */
    private fun nextOccurrence(month: Int, day: Int): LocalDate? = (today.year..today.year + YEARS_BETWEEN_LEAP_DAYS)
        .firstNotNullOfOrNull { year -> dateOrNull(year, month, day)?.takeIf { it >= today } }

    private fun readRelativeDay(index: Int): DateMatch? = relativeDays.firstNotNullOfOrNull { (role, days) ->
        scope.roleAt(index, role)?.let { DateMatch(it.end, today.plusDays(days)) }
    }

    /** A day of the week, alone or in the current, the next or the last week. */
    private fun readWeekday(index: Int): DateMatch? {
        val alone = scope.weekdayAt(index)?.let { weekday ->
            DateMatch(index + 1, today.plusDays((daysUntil(weekday) + DAYS_IN_WEEK) % DAYS_IN_WEEK))
        }
        return alone ?: relativeWeeks.firstNotNullOfOrNull { (role, weeks) ->
            val position = scope.roleAt(index, role)?.end
            val weekday = position?.let { scope.weekdayAt(it) }
            weekday?.let { DateMatch(position + 1, today.plusDays(daysUntil(it) + weeks * DAYS_IN_WEEK)) }
        }
    }

    /** Days from today to a [weekday] of the current week, which starts as in ISO 8601. */
    private fun daysUntil(weekday: Int): Long = (weekday - today.dayOfWeek.value).toLong()

    private fun dateOrNull(year: Int, month: Int, day: Int): LocalDate? =
        if (month in 1..MONTHS && day in 1..YearMonth.of(year, month).lengthOfMonth()) {
            LocalDate.of(year, month, day)
        } else {
            null
        }

    private companion object {
        const val YEAR_DIGITS = 4
        const val YEARS_BETWEEN_LEAP_DAYS = 8
        const val DAYS_IN_WEEK = 7L
        const val MONTHS = 12
        val relativeDays =
            listOf(DateTimeRule.today to 0L, DateTimeRule.tomorrow to 1L, DateTimeRule.yesterday to -1L)
        val relativeWeeks = listOf(DateTimeRule.current to 0L, DateTimeRule.next to 1L, DateTimeRule.last to -1L)
    }
}

/** The whole number at [index] if it is written with that many digits. */
internal fun LiteralScope.numberAt(index: Int, digits: IntRange): Int? =
    (token(index) as? Token.Number)?.takeIf { it.isPlainInteger && it.text.length in digits }?.text?.toIntOrNull()

/** Whether this [sign] follows the previous token without a space. */
internal fun LiteralScope.isTight(index: Int, sign: String): Boolean =
    token(index).let { it is Token.Symbol && it.text == sign && !it.spaceBefore }
