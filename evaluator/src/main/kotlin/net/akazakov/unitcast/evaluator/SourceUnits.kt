package net.akazakov.unitcast.evaluator

import net.akazakov.unitcast.parser.core.Fraction
import net.akazakov.unitcast.parser.core.catalog.Dimension
import net.akazakov.unitcast.parser.core.tree.UnitExpression
import net.akazakov.unitcast.parser.core.tree.UnitFactor
import net.akazakov.unitcast.units.Turning
import net.akazakov.unitcast.units.UnitData
import net.akazakov.unitcast.units.dimension
import net.akazakov.unitcast.units.turning
import java.math.BigInteger

/** No unit that a person reads has a higher exponent. */
private const val MAX_EXPONENT = 99

/**
 * The unit of a product of [left] and [right] to the power of [exponent], 1 or -1. It is `null` if the result is a
 * plain number, or if a side has a dimension but no known unit: the other side must not get the credit.
 */
internal fun unitOfProduct(left: Measure, right: Measure, exponent: Int, dimension: Dimension): UnitExpression? {
    val isLeftUnknown = left.unit == null && !left.dimension.isNone
    val isRightUnknown = right.unit == null && !right.dimension.isNone
    val multiplier = left.unit
    val factors = right.unit?.factors?.map { it.copy(exponent = it.exponent * exponent) }
    return when {
        isLeftUnknown || isRightUnknown -> null
        factors == null -> multiplier
        multiplier == null && exponent == 1 -> right.unit
        else -> simplified(multiplier?.factors.orEmpty() + factors, dimension)
    }
}

/**
 * Combines units of the same dimension into the first of them. If one of the rest alone has the [dimension] of the
 * result, it is enough: a distance divided by a speed is shown in hours, and not in miles for each mile an hour.
 */
private fun simplified(factors: List<UnitFactor>, dimension: Dimension): UnitExpression? {
    val merged = factors.fold(emptyList(), ::merge)
    val single = merged.singleOrNull {
        !it.unit.dimension.isNone && UnitExpression(listOf(it)).dimension() == dimension
    }?.takeUnless { countsTurns(it, merged - it) }
    val whole = UnitExpression(merged)
    return when {
        single != null -> UnitExpression(listOf(single))

        whole.dimension() != dimension -> null

        // 1 Hz × 3 s is the number 3. Only an angle is a unit without a dimension.
        dimension.isNone && merged.none { it.unit.dimension.isNone } -> null

        else -> whole
    }
}

/**
 * Whether an angle among the [others] says what the [single] unit counts: 60 revolutions a minute are not 60 a minute.
 * A length or an energy times an angle is just a length or an energy.
 */
private fun countsTurns(single: UnitFactor, others: List<UnitFactor>): Boolean {
    val isRate = single.exponent < 0 || single.unit.dimension == UnitData.catalog.duration
    return isRate && single.turning == null && others.any { it.turning != null }
}

private val UnitFactor.turning: Turning? get() = UnitExpression(listOf(this)).turning()

private fun merge(factors: List<UnitFactor>, next: UnitFactor): List<UnitFactor> {
    val same = factors.find { factor ->
        val isSameKind = if (next.unit.dimension.isNone) {
            next.turning == Turning.Angle && factor.turning == Turning.Angle
        } else {
            factor.unit.dimension == next.unit.dimension
        }
        factor.unit == next.unit || isSameKind
    }
    val exponent = (same?.exponent ?: 0) + next.exponent
    return when {
        same == null -> factors + next
        exponent == 0 -> factors - same
        else -> factors.map { if (it === same) it.copy(exponent = exponent) else it }
    }
}

/** The unit with all exponents multiplied, or `null` if one of them is not a whole number any more. */
internal fun UnitExpression.raisedTo(power: Fraction): UnitExpression? {
    val limit = MAX_EXPONENT.toBigInteger()
    val exponents = factors.map { Fraction.of(it.exponent) * power }
    val isReadable = exponents.all {
        it.denominator == BigInteger.ONE && it.sign != 0 && it.numerator.abs() <= limit
    }
    return if (isReadable) {
        UnitExpression(
            factors.zip(exponents) { factor, exponent -> factor.copy(exponent = exponent.numerator.toInt()) },
        )
    } else {
        null
    }
}
