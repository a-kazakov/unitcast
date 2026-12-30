package net.akazakov.unitcast.parser.rules.datetime

import net.akazakov.unitcast.parser.core.Fraction
import net.akazakov.unitcast.parser.core.Reason
import net.akazakov.unitcast.parser.core.Span
import net.akazakov.unitcast.parser.core.rule.LiteralMatch
import net.akazakov.unitcast.parser.core.rule.LiteralScope
import net.akazakov.unitcast.parser.core.rule.Operand
import net.akazakov.unitcast.parser.core.rule.Outcome
import net.akazakov.unitcast.parser.core.rule.ValueType
import net.akazakov.unitcast.parser.core.rule.WordMatch
import net.akazakov.unitcast.parser.core.rule.WrittenUnit
import net.akazakov.unitcast.parser.core.token.Token
import net.akazakov.unitcast.parser.core.tree.DateValue
import net.akazakov.unitcast.parser.core.tree.Moment
import net.akazakov.unitcast.parser.core.tree.NamedZone
import net.akazakov.unitcast.parser.core.tree.TimeOfDay
import java.math.BigDecimal
import java.time.LocalTime

/** Reads one point in time, or a duration that is written with colons. */
internal class DateTimeReader(private val scope: LiteralScope) {
    private val dates = DateReader(scope)
    private val clocks = ClockReader(scope)
    private val zones = ZoneReader(scope)

    fun read(): List<LiteralMatch> {
        val date = dates.read(scope.start)
        return when {
            date != null -> listOf(readDateAndTime(date))
            else -> listOfNotNull(readNow(), readTime()) + readDurations()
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
    )

    /** A date and the time after it, if there is one. An impossible part spoils the whole phrase. */
    private fun readDateAndTime(date: DateMatch): LiteralMatch {
        val time = readTimeAfter(date)
        val end = time?.end ?: date.end
        val span = scope.span(scope.start, end)
        val outcome = when {
            date.date == null || (time != null && time.time == null) -> Outcome.Rejected(Reason.InvalidNumber)

            time?.time == null -> Outcome.Accepted(Operand(DateValue(date.date, span), ValueType.Day))

            else -> {
                val node = Moment(date.date.atTime(time.time), time.zone ?: scope.context.here, span)
                Outcome.Accepted(Operand(node, ValueType.Moment))
            }
        }
        return LiteralMatch(end, outcome)
    }

    private fun readTimeAfter(date: DateMatch): TimeMatch? {
        val separator = scope.roleAt(date.end, DateTimeRule.isoSeparator)
            ?.takeIf { date.isIso && !scope.token(date.end).spaceBefore }
        val isComma = scope.token(date.end).let { it is Token.Symbol && it.text == "," }
        val index = separator?.end ?: if (isComma) date.end + 1 else date.end
        return readTimeAt(index) { if (date.isIso) zones.readIso(it) else zones.read(it) }
    }

    private fun readTime(): LiteralMatch? = readTimeAt(scope.start, zones::read)?.let { match ->
        val time = match.time
        val outcome = if (time == null) {
            Outcome.Rejected(Reason.InvalidNumber)
        } else {
            val node = TimeOfDay(time, match.zone, scope.span(scope.start, match.end))
            Outcome.Accepted(Operand(node, ValueType.TimeOfDay))
        }
        LiteralMatch(match.end, outcome)
    }

    private fun readTimeAt(index: Int, readZone: (Int) -> WordMatch<NamedZone?>?): TimeMatch? {
        val clock = clocks.read(index)?.let { WordMatch(it.end, it.time) } ?: readNamedTime(index)
        return clock?.let {
            val zone = readZone(it.end)
            val isZonePossible = zone == null || zone.value != null
            TimeMatch(zone?.end ?: it.end, it.value.takeIf { isZonePossible }, zone?.value)
        }
    }

    private fun readNamedTime(index: Int): WordMatch<LocalTime?>? =
        scope.roleAt(index, DateTimeRule.noon)?.let { WordMatch(it.end, LocalTime.NOON) }
            ?: scope.roleAt(index, DateTimeRule.midnight)?.let { WordMatch(it.end, LocalTime.MIDNIGHT) }

    /** Digits with a colon before a unit of duration are a number of it and its sixtieths. */
    private fun readDurations(): List<LiteralMatch> {
        val clock = clocks.read(scope.start)?.takeIf { it.isDuration } ?: return emptyList()
        val span = scope.span(scope.start, clock.end)
        return scope.unitsAt(clock.end).mapNotNull { unit ->
            unit.toLiteral { written ->
                val sixtieths = clock.sixtieths
                when {
                    !startsWithDuration(written) -> null
                    sixtieths == null -> Outcome.Rejected(Reason.InvalidNumber)
                    else -> numberOf(sixtieths, span).then { scope.context.algebra.quantity(it, written) }
                }
            }
        }
    }

    private fun startsWithDuration(unit: WrittenUnit): Boolean {
        val first = unit.expression.factors.first()
        return first.exponent == 1 && first.unit.dimension == scope.context.moments.duration
    }

    /** A decimal number if there is an exact one, and a division otherwise. */
    private fun numberOf(value: Fraction, span: Span): Outcome {
        val numerator = value.numerator.toBigDecimal()
        val denominator = value.denominator.toBigDecimal()
        val isDecimal = BigDecimal.TEN.pow(MAX_DECIMALS).remainder(denominator).signum() == 0
        return if (isDecimal) {
            Outcome.Accepted(Operand.number(numerator.divide(denominator), span))
        } else {
            scope.context.algebra.divide(Operand.number(numerator, span), Operand.number(denominator, span))
        }
    }

    private companion object {
        const val MAX_DECIMALS = 20
    }
}
