package net.akazakov.unitcast.parser.core.rule

import net.akazakov.unitcast.parser.core.Span
import net.akazakov.unitcast.parser.core.catalog.CatalogUnit
import net.akazakov.unitcast.parser.core.catalog.Dimension
import net.akazakov.unitcast.parser.core.tree.Binary
import net.akazakov.unitcast.parser.core.tree.Convert
import net.akazakov.unitcast.parser.core.tree.DateValue
import net.akazakov.unitcast.parser.core.tree.Moment
import net.akazakov.unitcast.parser.core.tree.NamedZone
import net.akazakov.unitcast.parser.core.tree.Node
import net.akazakov.unitcast.parser.core.tree.NumberLiteral
import net.akazakov.unitcast.parser.core.tree.Operator
import net.akazakov.unitcast.parser.core.tree.Quantity
import net.akazakov.unitcast.parser.core.tree.Target
import net.akazakov.unitcast.parser.core.tree.TimeOfDay
import java.time.LocalDate
import java.time.ZonedDateTime

/** The operations on points in time. A moment is not an amount: only a duration can be added to it. */
public class MomentAlgebra internal constructor(
    private val now: ZonedDateTime,
    private val here: NamedZone,
    /** The unit of the first number of a duration with colons. */
    public val clock: CatalogUnit,
) {
    /** The dimension of the quantities that can be added to a moment. */
    public val duration: Dimension get() = clock.dimension

    /** Whether [operand] is a time of day without a zone. */
    public fun isBareTime(operand: Operand): Boolean = operand.undatedTime() != null

    /** Whether [operand] is a quantity that can be added to a moment. */
    public fun isDuration(operand: Operand): Boolean =
        operand.type.kind == ValueType.Kind.Quantity && operand.type.dimension == duration

    /**
     * Where a [duration] from now begins, for the word at [span]: with the current day if it is a whole number of
     * units longer than that of the [clock], which are counted on the calendar, and otherwise at this moment.
     */
    public fun startOf(duration: Operand, span: Span): Operand = if (duration.node.isWholeAbove(clock)) {
        Operand(DateValue(now.toLocalDate(), span), ValueType.Day)
    } else {
        Operand(Moment(now.toLocalDateTime(), here, span), ValueType.Moment)
    }

    /** A time of day as a moment of the current date in its zone; other operands do not change. */
    public fun anchor(operand: Operand): Operand = when (val node = operand.node) {
        is TimeOfDay -> anchor(node, daysLater = 0)
        else -> operand
    }

    /** A time of day as its next moment from now on; other operands do not change. */
    public fun next(operand: Operand): Operand {
        val time = operand.node as? TimeOfDay ?: return operand
        val isOver = time.time < now.withZoneSameInstant((time.zone ?: here).id).toLocalTime()
        return anchor(time, daysLater = if (isOver) 1 else 0)
    }

    /**
     * The time from [start] to [end], which have to be moments, days or times of day. If both are times of day
     * without a zone and the end is before the start, the end is on the next day. There is no answer if one of them
     * is on a clock that shows each number twice a day.
     */
    public fun interval(start: Operand, end: Operand): Outcome {
        val first = start.undatedTime()
        val last = end.undatedTime()
        return when {
            !start.type.isMoment || !end.type.isMoment -> incompatible

            isShifted(start) || isShifted(end) -> incompatible

            first != null && last != null && last.time < first.time ->
                difference(anchor(last, daysLater = 1), anchor(start))

            else -> difference(end, start)
        }
    }

    internal fun add(left: Operand, right: Operand): Outcome = when {
        left.type.isMoment && isDuration(right) -> shifted(anchor(left), right, Operator.Add)
        isDuration(left) && right.type.isMoment -> shifted(anchor(right), left, Operator.Add)
        else -> incompatible
    }

    internal fun subtract(left: Operand, right: Operand): Outcome = when {
        left.type.isMoment && isDuration(right) -> shifted(anchor(left), right, Operator.Subtract)
        !left.type.isMoment || !right.type.isMoment -> incompatible
        isShifted(left) || isShifted(right) -> incompatible
        else -> difference(left, right)
    }

    /**
     * Shows the moment [value] in the form [target]. Of two zones after a time without one, with or without a day, the
     * first is that of the time: `noon in one place in another`.
     */
    internal fun convert(value: Operand, target: Target, span: Span): Outcome {
        val zone = (target as? Target.Zone)?.zone
        val moment = if (zone == null) value else value.chain.singleOrNull() ?: value
        val chain = listOfNotNull(zone?.let { value.placedIn(it) })
        return if (value.type.isMoment) {
            Outcome.Accepted(Operand(Convert(anchor(moment).node, target, span), ValueType.Moment, chain))
        } else {
            incompatible
        }
    }

    private fun difference(end: Operand, start: Operand): Outcome {
        val (last, first) = listOf(end, start).let { all -> if (all.all(::isBareTime)) all else all.map(::anchor) }
        return Outcome.Accepted(Operand(binary(Operator.Subtract, last, first), ValueType.quantity(duration)))
    }

    private fun anchor(time: TimeOfDay, daysLater: Long): Operand {
        val zone = time.zone ?: here
        val today: LocalDate = now.withZoneSameInstant(zone.id).toLocalDate()
        val moment = Moment(today.plusDays(daysLater).atTime(time.time), zone, time.span, time.isShifted)
        return Operand(moment, ValueType.Moment)
    }
}

/**
 * Shows the moment [value] in the form [target]. A day and a zone, in either order, ask for the day in this zone.
 */
internal fun MomentAlgebra.show(value: Operand, target: Target, span: Span): Outcome {
    val shown = value.node as? Convert
    val day = shown?.let { dayIn(it.target, target) }
    return if (shown == null || day == null) {
        convert(value, target, span)
    } else {
        // A date has the same name everywhere.
        val own = if (shown.value is DateValue) Target.Day() else day
        Outcome.Accepted(Operand(Convert(shown.value, own, span), ValueType.Moment))
    }
}

/** The target of a query that asks for a day and for a zone, one after the other, or `null` for any other one. */
private fun dayIn(first: Target, second: Target): Target.Day? = when {
    second == Target.Day() -> (first as? Target.Zone)?.let { Target.Day(it.zone) }
    first == Target.Day() -> (second as? Target.Zone)?.let { Target.Day(it.zone) }
    else -> null
}

/** Whether this is written in whole numbers of units that are longer than [unit]. */
private fun Node.isWholeAbove(unit: CatalogUnit): Boolean = when (this) {
    is Quantity -> {
        val number = (magnitude as? NumberLiteral)?.value
        val isLonger = this.unit.factors.singleOrNull()?.let { it.unit.sizeRank > unit.sizeRank } == true
        isLonger && number != null && number.stripTrailingZeros().scale() <= 0
    }

    is Binary -> operator == Operator.Add && left.isWholeAbove(unit) && right.isWholeAbove(unit)

    else -> false
}

private fun binary(operator: Operator, left: Operand, right: Operand): Binary =
    Binary(operator, left.node, right.node, left.node.span.union(right.node.span))

private fun shifted(moment: Operand, duration: Operand, operator: Operator): Outcome =
    Outcome.Accepted(Operand(binary(operator, moment, duration), ValueType.Moment))

/** This time in [zone], or `null` if the text gives it another one. The chain of a moment is its day and its time. */
private fun Operand.placedIn(zone: NamedZone): Operand? {
    val time = (chain.lastOrNull() ?: this).undatedTime() ?: return null
    return when (val moment = node) {
        is Moment -> Operand(moment.copy(zone = zone), ValueType.Moment)
        else -> Operand(time.copy(zone = zone), ValueType.TimeOfDay)
    }
}

private fun isShifted(time: Operand): Boolean =
    (time.node as? TimeOfDay)?.isShifted == true || (time.node as? Moment)?.isShifted == true

private fun Operand.undatedTime(): TimeOfDay? = (node as? TimeOfDay)?.takeIf { it.zone == null }
