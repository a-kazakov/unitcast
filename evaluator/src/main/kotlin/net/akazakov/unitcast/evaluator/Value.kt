package net.akazakov.unitcast.evaluator

import net.akazakov.unitcast.parser.core.Fraction
import net.akazakov.unitcast.parser.core.catalog.Dimension
import net.akazakov.unitcast.parser.core.tree.NamedZone
import net.akazakov.unitcast.parser.core.tree.Target
import net.akazakov.unitcast.parser.core.tree.UnitExpression
import java.time.ZonedDateTime

/** What a part of the tree is worth. */
internal sealed interface Value

/** A number of base units. */
internal class Measure(
    val value: Scalar,
    val dimension: Dimension,
    /** How the operands suggest to show it; `null` for a plain number, or if they suggest nothing. */
    val source: Target? = null,
    /** The zero of the scale of [source] in base units. It is not 0 for temperatures in degrees. */
    val zero: Fraction = Fraction.Zero,
    /** Set for a duration that the calendar may have to count. */
    val span: CalendarSpan? = null,
    /** Set for a calculated number of degrees. It counts from [zero] too, but unlike 20 °C it can be multiplied. */
    val isStep: Boolean = false,
) : Value {
    val unit: UnitExpression? get() = (source as? Target.Unit)?.expression
}

/** A moment that the clock of a [zone] shows. */
internal class PointValue(val at: ZonedDateTime, val zone: NamedZone, val isDay: Boolean) : Value {
    /** The day it is in this [zone] at that time. A date is the same day everywhere. */
    fun dayIn(zone: NamedZone): PointValue {
        val there = if (isDay) at else at.withZoneSameInstant(zone.id)
        return PointValue(there.toLocalDate().atStartOfDay(zone.id), zone, isDay = true)
    }
}

/** A duration as people count it: months and days follow the calendar, seconds are elapsed time. */
internal class CalendarSpan(val months: Fraction, val days: Fraction, val seconds: Fraction) {
    operator fun plus(other: CalendarSpan): CalendarSpan =
        CalendarSpan(months + other.months, days + other.days, seconds + other.seconds)

    operator fun times(factor: Fraction): CalendarSpan = CalendarSpan(months * factor, days * factor, seconds * factor)

    operator fun unaryMinus(): CalendarSpan = this * -Fraction.One

    companion object {
        fun ofMonths(months: Fraction): CalendarSpan = CalendarSpan(months, Fraction.Zero, Fraction.Zero)

        fun ofDays(days: Fraction): CalendarSpan = CalendarSpan(Fraction.Zero, days, Fraction.Zero)

        fun ofSeconds(seconds: Fraction): CalendarSpan = CalendarSpan(Fraction.Zero, Fraction.Zero, seconds)
    }
}

internal fun plain(value: Scalar): Measure = Measure(value, Dimension.None)

internal fun plain(value: Fraction): Measure = plain(value.toScalar())
