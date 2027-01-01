package net.akazakov.unitcast.converter

import net.akazakov.unitcast.parser.core.Fraction
import net.akazakov.unitcast.parser.core.tree.UnitExpression
import net.akazakov.unitcast.units.Conversion
import net.akazakov.unitcast.units.absolute
import net.akazakov.unitcast.units.compareTo
import net.akazakov.unitcast.units.toDecimal
import java.math.BigInteger
import java.math.RoundingMode

/** More digits than anybody sees, to round from. */
private const val WORKING_DIGITS = 40

/** The rest of an amount is not rounded if it has no more digits than this. */
private const val SHORT_DIGITS = 6

/**
 * An [amount] of base units, as the first of the [units] counts them, in whole numbers of all these units but the
 * smallest, which gets the rest. Only the rest is rounded, and only once: if it then makes one more of the unit before
 * it, nothing is left, so there are never 12 inches after the feet.
 */
internal fun combinedAnswer(amount: Fraction, units: List<UnitExpression>, conversion: Conversion): Answer.Combined {
    fun sizeOf(unit: UnitExpression): Fraction =
        checkNotNull(conversion.factorOf(unit)) { "the evaluator needs all rates" } /
            conversion.turnFactor(units.first(), unit)

    val parts = units.map { it to sizeOf(it) }.sortedWith { one, other -> other.second.compareTo(one.second) }
    val sizes = parts.map { it.second }
    val exact = divided(amount.absolute(), sizes)
    val rest = roundedRest(exact.last())
    val next = sizes[sizes.lastIndex - 1]
    val whole = amount / sizes.last()
    val error = exact.last() - rest
    val (numbers, sum) = when {
        rest * sizes.last() >= next -> {
            val rounded = amount.absolute() - exact.last() * sizes.last() + next
            divided(rounded, sizes) to rounded / sizes.last()
        }

        exact.dropLast(1).any { it.sign != 0 } -> exact.dropLast(1) + rest to whole.absolute() - error

        // Alone, it is a usual quantity, which the interface rounds.
        else -> exact to whole.absolute()
    }
    val all = parts.zip(numbers) { (unit), number -> Answer.Combined.Part(number, unit) }
    return Answer.Combined(
        amount.sign < 0,
        all.filter { it.number.sign != 0 }.ifEmpty { listOf(all.last()) },
        Answer.Quantity(whole, parts.last().first),
        sum,
    )
}

/** Whole numbers of all [sizes] but the last one, which gets what is left. */
private fun divided(amount: Fraction, sizes: List<Fraction>): List<Fraction> {
    var rest = amount
    val whole = sizes.dropLast(1).map { size ->
        val number = (rest / size).let { Fraction.of(it.numerator / it.denominator, BigInteger.ONE) }
        rest -= number * size
        number
    }
    return whole + rest / sizes.last()
}

private fun roundedRest(rest: Fraction): Fraction {
    val number = rest.toDecimal(WORKING_DIGITS).stripTrailingZeros()
    return Fraction.of(if (number.precision() <= SHORT_DIGITS) number else number.setScale(2, RoundingMode.HALF_UP))
}
