package net.akazakov.unitcast.parser.rules.datetime

import net.akazakov.unitcast.parser.core.Reason
import net.akazakov.unitcast.parser.core.rule.LiteralMatch
import net.akazakov.unitcast.parser.core.rule.LiteralScope
import net.akazakov.unitcast.parser.core.rule.Operand
import net.akazakov.unitcast.parser.core.rule.Outcome
import net.akazakov.unitcast.parser.core.rule.ValueType
import net.akazakov.unitcast.parser.core.rule.WordMatch
import net.akazakov.unitcast.parser.core.token.Token
import net.akazakov.unitcast.parser.core.tree.DateValue
import net.akazakov.unitcast.parser.core.tree.Moment
import net.akazakov.unitcast.parser.core.tree.NamedZone
import net.akazakov.unitcast.parser.core.tree.TimeOfDay
import java.time.LocalTime

/** Reads one point in time. */
internal class DateTimeReader(private val scope: LiteralScope) {
    private val dates = DateReader(scope)
    private val clocks = ClockReader(scope)
    private val zones = ZoneReader(scope)

    fun read(): List<LiteralMatch> {
        val date = dates.read(firstIndex())
        return when {
            date != null -> listOf(readDateAndTime(date))
            else -> listOfNotNull(readNow(), readTime(), ZoneFirstReader(scope).read()) + DurationReader(scope).read()
        }
    }

    private fun readNow(): LiteralMatch? = scope.roleAt(scope.start, DateTimeRule.now)?.let {
        val node = Moment(scope.context.now.toLocalDateTime(), scope.context.here, scope.span(scope.start, it.end))
        LiteralMatch(it.end, Outcome.Accepted(Operand(node, ValueType.Moment)))
    }

    private class TimeMatch(
        val end: Int,
        /** `null` if there is no such time or zone. */
        val time: LocalTime?,
        val zone: NamedZone?,
        val isShifted: Boolean,
        val isOfWholeDay: Boolean,
        val isLastResort: Boolean,
    )

    private fun readDateAndTime(date: DateMatch): LiteralMatch {
        val time = readTimeAfter(date)
        return join(date, time, time?.end ?: date.end)
    }

    /** A date and a time up to the token [end]. An impossible part spoils the whole phrase. */
    private fun join(date: DateMatch, time: TimeMatch?, end: Int): LiteralMatch {
        val span = scope.span(scope.start, end)
        val outcome = when {
            date.date == null || (time != null && time.time == null) -> Outcome.Rejected(Reason.InvalidNumber)

            time?.time == null -> Outcome.Accepted(Operand(DateValue(date.date, span), ValueType.Day))

            else -> {
                val node = Moment(date.date.atTime(time.time), time.zone ?: scope.context.here, span, time.isShifted)
                val day = Operand(DateValue(date.date, span), ValueType.Day)
                val timeOfDay = Operand(TimeOfDay(time.time, time.zone, span, time.isShifted), ValueType.TimeOfDay)
                Outcome.Accepted(Operand(node, ValueType.Moment, chain = listOf(day, timeOfDay)))
            }
        }
        // The name of a unit can begin with a month.
        val isLastResort = scope.unitNamesAt(scope.start + 1).any { it.end > end }
        return LiteralMatch(end, outcome, isLastResort)
    }

    private fun readTimeAfter(date: DateMatch): TimeMatch? {
        val separator = scope.roleAt(date.end, DateTimeRule.isoSeparator)
            ?.takeIf { date.isIso && !scope.token(date.end).spaceBefore }
        val isComma = scope.token(date.end).let { it is Token.Symbol && it.text == "," }
        val index = separator?.end ?: if (isComma) date.end + 1 else date.end
        return readTimeAt(index) { if (date.isIso) zones.readIso(it) else zones.read(it) }
    }

    /** A time, and the date after it, if there is one. */
    private fun readTime(): LiteralMatch? {
        val time = readTimeAt(scope.start, zones::read) ?: readTimeAt(firstIndex(), zones::read)
        return time?.let { match ->
            val moment = dates.read(match.end)?.let { join(it, match, it.end) }
            moment?.let { LiteralMatch(it.end, it.outcome, match.isLastResort) } ?: readTimeOfDay(match)
        }
    }

    /** A word such as "at" says nothing at the beginning of the query. */
    private fun firstIndex(): Int =
        scope.roleAt(scope.start, DateTimeRule.at)?.end?.takeIf { scope.start == 0 } ?: scope.start

    private fun readTimeOfDay(match: TimeMatch): LiteralMatch {
        val time = match.time
        val outcome = if (time == null) {
            Outcome.Rejected(Reason.InvalidNumber)
        } else {
            val span = scope.span(scope.start, match.end)
            val node = TimeOfDay(time, match.zone, span, match.isShifted, match.isOfWholeDay)
            Outcome.Accepted(Operand(node, ValueType.TimeOfDay))
        }
        return LiteralMatch(match.end, outcome, match.isLastResort)
    }

    private fun readTimeAt(index: Int, readZone: (Int) -> WordMatch<NamedZone?>?): TimeMatch? {
        val digits = clocks.read(index)
        val clock = digits?.let { WordMatch(it.end, it.time) } ?: readNamedTime(index)
        return clock?.let {
            val zone = readZone(it.end)
            val isZonePossible = zone == null || zone.value != null
            // The name of a place can be a small word that goes on after an amount.
            val isWord = listOf(DateTimeRule.per, DateTimeRule.lasting, DateTimeRule.at).any { role ->
                scope.roleAt(it.end, role) != null
            }
            val isLastResort = (zone == null || isWord) && digits?.isLastResort == true
            val time = it.value.takeIf { isZonePossible }
            val end = zone?.end ?: it.end
            TimeMatch(end, time, zone?.value, digits?.isShifted == true, digits?.isOfWholeDay == true, isLastResort)
        }
    }

    private fun readNamedTime(index: Int): WordMatch<LocalTime?>? =
        scope.roleAt(index, DateTimeRule.noon)?.let { WordMatch(it.end, LocalTime.NOON) }
            ?: scope.roleAt(index, DateTimeRule.midnight)?.let { WordMatch(it.end, LocalTime.MIDNIGHT) }
}
