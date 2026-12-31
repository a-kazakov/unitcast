package net.akazakov.unitcast.evaluator

import net.akazakov.unitcast.parser.core.Fraction
import net.akazakov.unitcast.parser.core.Span
import net.akazakov.unitcast.parser.core.catalog.CatalogUnit
import net.akazakov.unitcast.parser.core.tree.Binary
import net.akazakov.unitcast.parser.core.tree.Node
import net.akazakov.unitcast.parser.core.tree.NumberLiteral
import net.akazakov.unitcast.parser.core.tree.Operator
import net.akazakov.unitcast.parser.core.tree.Quantity
import net.akazakov.unitcast.parser.core.tree.UnitExpression
import net.akazakov.unitcast.parser.core.tree.UnitFactor
import net.akazakov.unitcast.units.CalendarUnits
import net.akazakov.unitcast.units.UnitData
import java.math.BigInteger

private val secondsPerHour = Fraction.of(3_600)

/** What remains of a month after the whole ones is a fraction of one with the usual length. */
internal val daysPerMonth: Fraction = checkNotNull(UnitData.definitionOf(CalendarUnits.month).length).days

/** A denominator without other primes has a decimal form. */
private val decimalPrimes = listOf(2, 5).map { it.toBigInteger() }

/** This time as whole months, days and hours, such as `1 month + 15 days`. */
internal fun CalendarSpan.toNode(place: Span): Node {
    val whole = (months.numerator / months.denominator).toFraction()
    val allDays = days + (months - whole) * daysPerMonth
    return listOf(
        whole to CalendarUnits.month,
        allDays to CalendarUnits.day,
        seconds / secondsPerHour to CalendarUnits.hour,
    )
        .filter { (count) -> count.sign != 0 }
        .ifEmpty { listOf(Fraction.Zero to CalendarUnits.day) }
        .map<Pair<Fraction, CatalogUnit>, Node> { (count, unit) -> quantityOf(count, unit, place) }
        .reduce { sum, part -> Binary(Operator.Add, sum, part, place) }
}

/** An exact number of units: a decimal number, or its quotient and the part of the denominator that needs one. */
private fun quantityOf(count: Fraction, unit: CatalogUnit, place: Span): Quantity {
    val divisor = decimalPrimes.fold(count.denominator) { rest, prime ->
        generateSequence(rest) { it / prime }.first { it.mod(prime).signum() != 0 }
    }
    val dividend = NumberLiteral(checkNotNull((count * divisor.toFraction()).toDecimalOrNull()), written = null, place)
    val magnitude = if (divisor == BigInteger.ONE) {
        dividend
    } else {
        Binary(Operator.Divide, dividend, NumberLiteral(divisor.toBigDecimal(), written = null, place), place)
    }
    return Quantity(magnitude, UnitExpression(listOf(UnitFactor(unit, exponent = 1, place))), place)
}
