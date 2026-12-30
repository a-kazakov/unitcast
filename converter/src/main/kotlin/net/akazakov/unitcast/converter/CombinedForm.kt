package net.akazakov.unitcast.converter

import net.akazakov.unitcast.parser.core.Fraction
import net.akazakov.unitcast.parser.core.catalog.CatalogUnit
import net.akazakov.unitcast.parser.core.catalog.Dimension
import net.akazakov.unitcast.units.UnitData
import net.akazakov.unitcast.units.absolute
import java.math.BigInteger

/** The number of the last unit is a multiple of one over this. */
private val steps = BigInteger.valueOf(1000)

/** Nobody can read a longer number of the first unit. In weeks, this is more than the age of the universe. */
private val largestNumber = BigInteger.TEN.pow(12)

/**
 * An amount of [value] base units as a sum such as `1h30m`. It is `null` if no such form exists for this [dimension],
 * or if it has a single part, which would say nothing new.
 */
internal fun combinedFormOf(value: Fraction, dimension: Dimension): Answer.Combined? {
    if (UnitData.parts.first().first.dimension != dimension) return null
    fun sizeOf(unit: CatalogUnit) = UnitData.definitionOf(unit).scale.factor
    val (lastUnit, lastSymbol) = UnitData.parts.last()
    val smallest = sizeOf(lastUnit)
    // The whole amount is rounded and not its parts, so that no part gets as large as the next unit.
    var rest = rounded(value.absolute() / smallest * Fraction.of(steps, BigInteger.ONE))
    val numbers = UnitData.parts.dropLast(1).map { (unit, symbol) ->
        val (number, left) = rest.divideAndRemainder((sizeOf(unit) / smallest).numerator * steps)
        rest = left
        Answer.Combined.Part(Fraction.of(number, BigInteger.ONE), unit, symbol)
    }
    val last = Answer.Combined.Part(Fraction.of(rest, steps), lastUnit, lastSymbol)
    val parts = (numbers + last).filter { it.number.sign != 0 }
    val isReadable = numbers.first().number.numerator < largestNumber
    return if (parts.size > 1 && isReadable) Answer.Combined(value.sign < 0, parts) else null
}

private fun rounded(value: Fraction): BigInteger = (value + Fraction.of(1, 2)).let { it.numerator / it.denominator }
