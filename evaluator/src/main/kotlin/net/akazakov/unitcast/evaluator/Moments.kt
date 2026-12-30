package net.akazakov.unitcast.evaluator

import net.akazakov.unitcast.evaluator.EvaluationError.Reason
import net.akazakov.unitcast.parser.core.Fraction
import net.akazakov.unitcast.parser.core.catalog.CatalogUnit
import net.akazakov.unitcast.parser.core.tree.NamedZone
import net.akazakov.unitcast.parser.core.tree.Target
import net.akazakov.unitcast.units.CalendarUnits
import net.akazakov.unitcast.units.UnitData
import java.math.BigDecimal
import java.math.BigInteger
import java.time.DateTimeException
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZonedDateTime
import java.time.temporal.ChronoUnit

private val duration = UnitData.catalog.duration
private val hour = Target.Unit(unitOf(CalendarUnits.hour))
private val day = Target.Unit(unitOf(CalendarUnits.day))

private fun unitOf(unit: CatalogUnit) = UnitData.expression(unit.id)

private const val NANO_DIGITS = 9
private val nanosPerSecond = BigInteger.TEN.pow(NANO_DIGITS)
private val secondsPerDay = Fraction.of(86_400)

/** What is left of a month after the whole ones is a part of an average one. */
private val daysPerMonth = Fraction.of(averageMonth)

/** Moments, their differences and the durations that move them. [here] is where the user is. */
internal class Moments(private val here: NamedZone) {
    fun startOf(date: LocalDate): PointValue = inYearsOfTheCalendar {
        PointValue(date.atStartOfDay(here.id), here, isDay = true)
    }

    fun ofEpoch(seconds: Fraction): PointValue = inYearsOfTheCalendar {
        val (whole, nanos) = secondsAndNanos(seconds)
        PointValue(Instant.ofEpochSecond(whole, nanos).atZone(here.id), here, isDay = false)
    }

    /** Whole months, then whole days, and what is left as elapsed time. */
    fun shift(point: PointValue, time: CalendarSpan): PointValue = inYearsOfTheCalendar {
        val months = time.months.truncated()
        val allDays = time.days + (time.months - months.toFraction()) * daysPerMonth
        val days = allDays.truncated()
        val rest = time.seconds + (allDays - days.toFraction()) * secondsPerDay
        val (seconds, nanos) = secondsAndNanos(rest)
        val at = point.at.plusMonths(months.longValueExact()).plusDays(days.longValueExact())
            .plusSeconds(seconds).plusNanos(nanos)
        PointValue(at, point.zone, point.isDay && rest.sign == 0)
    }

    /** Days are counted on the calendar, everything else is elapsed time. */
    fun difference(left: PointValue, right: PointValue): Measure = if (left.isDay && right.isDay) {
        val days = ChronoUnit.DAYS.between(right.at.toLocalDate(), left.at.toLocalDate())
        val count = days.toBigInteger().toFraction()
        Measure((count * secondsPerDay).toScalar(), duration, day, span = CalendarSpan.ofDays(count))
    } else {
        elapsed(Duration.between(right.at, left.at))
    }

    /** The difference on the clock, which may be negative. */
    fun difference(left: LocalTime, right: LocalTime): Measure = elapsed(Duration.between(right, left))

    private fun elapsed(time: Duration): Measure {
        val seconds = Fraction.of(
            BigDecimal.valueOf(time.seconds) + BigDecimal.valueOf(time.nano.toLong(), NANO_DIGITS),
        )
        return Measure(seconds.toScalar(), duration, hour, span = CalendarSpan.ofSeconds(seconds))
    }

    private fun secondsAndNanos(seconds: Fraction): Pair<Long, Long> {
        val nanos = floor(seconds * nanosPerSecond.toFraction())
        val whole = floor(Fraction.of(nanos, nanosPerSecond))
        return whole.longValueExact() to (nanos - whole * nanosPerSecond).toLong()
    }

    private fun inYearsOfTheCalendar(calculate: () -> PointValue): PointValue {
        val point = try {
            calculate()
        } catch (_: DateTimeException) {
            fail(Reason.OutOfDomain)
        } catch (_: ArithmeticException) {
            fail(Reason.OutOfDomain)
        }
        return if (point.at.isReadable()) point else fail(Reason.OutOfDomain)
    }

    private fun ZonedDateTime.isReadable(): Boolean = year in 1..9999

    private fun Fraction.truncated(): BigInteger = numerator / denominator
}
