package net.akazakov.unitcast.parser.rules.datetime

import net.akazakov.unitcast.parser.core.rule.LiteralScope
import net.akazakov.unitcast.parser.core.rule.WordMatch
import net.akazakov.unitcast.parser.core.token.Token
import java.time.LocalDate
import java.time.YearMonth

private const val YEARS_BETWEEN_LEAP_DAYS = 8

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
        readDate(index)?.let(scope::withWeekday) ?: readRelativeDay(index) ?: readWeekday(index)

    private fun readDate(index: Int): DateMatch? = scope.digitDateAt(index) ?: readNamedMonth(index)

    /** The name of a month and a day in either order, and possibly a year on either side. */
    private fun readNamedMonth(index: Int): DateMatch? {
        val year = yearAt(index)
        val start = year?.end ?: index
        // After a number that only may be a year the day needs the month before it.
        val isYear = year == null || start > index + 1
        val date = monthAndDayAt(start) ?: if (isYear) dayAndMonthAt(start) else null
        return when {
            date == null -> null
            year == null -> withYear(date.end, date.value)
            else -> DateMatch(date.end, dateOrNull(year.value, date.value.monthValue, date.value.dayOfMonth))
        }
    }

    private fun monthAndDayAt(index: Int): WordMatch<MonthDay>? {
        val month = scope.monthAt(index)
        val day = month?.let { dayAt(scope.roleAt(it.end, DateTimeRule.of)?.end ?: it.end) }
        return day?.let { WordMatch(it.end, MonthDay(month.value, it.value)) }
    }

    private fun dayAndMonthAt(index: Int): WordMatch<MonthDay>? {
        scope.dottedDayAt(index)?.let { (day, month) -> return WordMatch(index + DOTTED_DAY, MonthDay(month, day)) }
        val day = dayAt(index)
        val month = day?.let { scope.monthAt(scope.roleAt(it.end, DateTimeRule.of)?.end ?: it.end) }
        return month?.let { WordMatch(it.end, MonthDay(it.value, day.value)) }
    }

    private class MonthDay(val monthValue: Int, val dayOfMonth: Int)

    /** A number of a day, possibly with the ending of an ordinal. */
    private fun dayAt(index: Int): WordMatch<Int>? = scope.dottedAt(index, 1..2)?.let { day ->
        val ending = scope.roleAt(index + 1, DateTimeRule.ordinal)?.takeIf { !scope.token(index + 1).spaceBefore }
        WordMatch(ending?.end ?: (index + 1), day)
    }

    private fun yearAt(index: Int): WordMatch<Int>? = scope.dottedAt(index, YEAR_DIGITS..YEAR_DIGITS)?.let { year ->
        WordMatch(scope.roleAt(index + 1, DateTimeRule.era)?.end ?: (index + 1), year)
    }

    private fun withYear(end: Int, date: MonthDay): DateMatch {
        val position = scope.roleAt(end, DateTimeRule.of)?.end ?: scope.afterComma(end)
        val year = yearAt(position)?.takeIf { scope.token(position).spaceBefore }
        return if (year != null) {
            DateMatch(year.end, dateOrNull(year.value, date.monthValue, date.dayOfMonth))
        } else {
            DateMatch(end, nextOccurrence(today, date.monthValue, date.dayOfMonth))
        }
    }

    private fun readRelativeDay(index: Int): DateMatch? = scope.roleAt(index, DateTimeRule.fromToday)?.let {
        DateMatch(it.end, today.plusDays(checkNotNull(it.value).toLong()))
    }

    /** A day of the week, alone or in the current, the next or the last week. */
    private fun readWeekday(index: Int): DateMatch? {
        val alone = scope.weekdayAt(index)
        // Its date may follow. There is no such day if it has another name.
        val date = alone?.let { readDate(scope.afterComma(it.end)) }
        if (date != null) {
            return DateMatch(date.end, date.date?.takeIf { it.dayOfWeek.value == alone.value }, date.isIso)
        }
        val inWeek = DateTimeRule.weeks.firstNotNullOfOrNull { week ->
            val whole = scope.roleAt(index, week.weekday)?.let { WordMatch(it.end, checkNotNull(it.value)) }
            val after = alone?.let { scope.roleAt(it.end, week.word) }?.let { WordMatch(it.end, alone.value) }
            val weekday = whole ?: after ?: scope.roleAt(index, week.word)?.let { scope.weekdayAt(it.end) }
            weekday?.let { DateMatch(it.end, today.plusDays(daysUntil(it.value) + week.offset * DAYS_IN_WEEK)) }
        }
        return inWeek ?: alone?.let {
            DateMatch(it.end, today.plusDays((daysUntil(it.value) + DAYS_IN_WEEK) % DAYS_IN_WEEK))
        }
    }

    /** Days from today to a [weekday] of the current week, which starts as in ISO 8601. */
    private fun daysUntil(weekday: Int): Long = (weekday - today.dayOfWeek.value).toLong()

    private companion object {
        const val DAYS_IN_WEEK = 7L
    }
}

/** The [date] with the name of its day in the week behind it. There is no such day if it has another name. */
private fun LiteralScope.withWeekday(date: DateMatch): DateMatch {
    val weekday = weekdayAt(afterComma(date.end))
    return if (date.date == null || weekday == null) {
        date
    } else {
        DateMatch(weekday.end, date.date.takeIf { it.dayOfWeek.value == weekday.value }, date.isIso)
    }
}

/** The first day with this name from [today] on. Some days do not exist every year. */
private fun nextOccurrence(today: LocalDate, month: Int, day: Int): LocalDate? =
    (today.year..today.year + YEARS_BETWEEN_LEAP_DAYS)
        .firstNotNullOfOrNull { year -> dateOrNull(year, month, day)?.takeIf { it >= today } }

/** The position behind a comma at [index], if there is one. */
internal fun LiteralScope.afterComma(index: Int): Int =
    if (token(index).let { it is Token.Symbol && it.text == "," }) index + 1 else index

/** The whole number at [index] if it is written with that many digits. */
internal fun LiteralScope.numberAt(index: Int, digits: IntRange): Int? =
    (token(index) as? Token.Number)?.takeIf { it.isPlainInteger && it.text.length in digits }?.text?.toIntOrNull()

/** The same, also with the dot of an ordinal, which belongs to the number where a dot is the decimal separator. */
private fun LiteralScope.dottedAt(index: Int, digits: IntRange): Int? = numberAt(index, digits)
    ?: (token(index) as? Token.Number)?.text?.takeIf { it.endsWith(".") }?.dropLast(1)
        ?.takeIf { it.length in digits }?.toIntOrNull()

/** Whether this [sign] follows the previous token without a space. */
internal fun LiteralScope.isTight(index: Int, sign: String): Boolean =
    token(index).let { it is Token.Symbol && it.text == sign && !it.spaceBefore }
