package net.akazakov.unitcast.evaluator

import net.akazakov.unitcast.evaluator.EvaluationError.Reason
import net.akazakov.unitcast.parser.core.Fraction
import net.akazakov.unitcast.parser.core.catalog.Dimension
import net.akazakov.unitcast.parser.core.tree.Notation
import net.akazakov.unitcast.parser.core.tree.RomanNumerals
import net.akazakov.unitcast.parser.core.tree.Target
import net.akazakov.unitcast.parser.core.tree.UnitExpression
import net.akazakov.unitcast.units.Conversion
import net.akazakov.unitcast.units.UnitData
import net.akazakov.unitcast.units.dimension
import java.math.BigInteger

private val duration = UnitData.clock.dimension

/** Turns numbers with units into base units, and changes the unit of an amount. */
internal class Quantities(private val conversion: Conversion) {
    /** How many base units a [unit] is. */
    fun factorOf(unit: UnitExpression): Fraction = conversion.factorOf(unit) ?: fail(Reason.MissingRate)

    /** How many base units one is in the form in which people read this [amount]. */
    fun sizeOf(amount: Measure): Fraction {
        val unit = amount.unit
        return when {
            unit != null -> factorOf(unit)
            amount.source == Target.Percent -> Fraction.of(1, 100)
            else -> Fraction.One
        }
    }

    context(_: RealMath)
    fun quantity(magnitude: Scalar, unit: UnitExpression): Measure {
        val zero = conversion.zeroOf(unit)
        val value = magnitude * factorOf(unit) + zero
        val dimension = unit.dimension()
        val span = magnitude.realOrNull()?.takeIf { dimension == duration }
            ?.let { spanOf(it, unit) ?: CalendarSpan.ofSeconds(it * factorOf(unit)) }
        return Measure(value, dimension, Target.Unit(unit), zero, span).aboveAbsoluteZero()
    }

    /**
     * The same amount in another form. A value of the inverse dimension becomes its reciprocal. Of several units, a
     * formula continues with the first one.
     */
    context(_: RealMath)
    fun convert(value: Measure, target: Target): Measure {
        val units = when (target) {
            is Target.Unit -> listOf(target.expression)
            is Target.Units -> target.expressions
            else -> return inForm(value, target)
        }
        // An unknown rate is an error even if the value does not need it.
        units.forEach(::factorOf)
        val unit = units.first()
        val turned = value.value * conversion.turnFactor(value.unit, unit)
        val dimension = unit.dimension()
        val zero = conversion.zeroOf(unit)
        return when {
            dimension == value.dimension -> Measure(turned, dimension, Target.Unit(unit), zero, value.span)
            else -> Measure(Scalar.One / turned, dimension, Target.Unit(unit), zero)
        }
    }

    /** A form of a number that does not denote a unit. */
    context(_: RealMath)
    private fun inForm(value: Measure, form: Target): Measure {
        val number = value.value.real()
        val shown = if (form is Target.Written) writable(number, form.notation) else number
        return Measure(shown.toScalar(), value.dimension, form)
    }

    /** The length of an amount of a single unit that the calendar counts, or `null`. */
    private fun spanOf(magnitude: Fraction, unit: UnitExpression): CalendarSpan? {
        val traits = unit.factors.singleOrNull()?.takeIf { it.exponent == 1 }
            ?.let { UnitData.definitionOf(it.unit).traits }
        val days = traits?.days
        val months = traits?.months
        return when {
            days != null -> CalendarSpan.ofDays(magnitude * Fraction.of(days))
            months != null -> CalendarSpan.ofMonths(magnitude * Fraction.of(months))
            else -> null
        }
    }
}

/** A longer divisor adds nothing to the digits. */
private val largestDivisor = BigInteger.valueOf(1_000_000)

/** The [number], if the [notation] has a form for it. */
private fun writable(number: Fraction, notation: Notation): Fraction {
    val isPossible = when (notation) {
        Notation.Roman ->
            number.denominator == BigInteger.ONE &&
                number.numerator.bitLength() < Int.SIZE_BITS && number.numerator.toInt() in RomanNumerals.possible

        Notation.Fraction -> number.denominator <= largestDivisor
    }
    return if (isPossible) number else fail(Reason.OutOfDomain)
}

internal fun percent(hundredths: Fraction): Measure =
    Measure((hundredths / Fraction.of(100)).toScalar(), Dimension.None, Target.Percent)

/** The number before the [unit] for this [value] in base units of the same dimension. */
public fun Conversion.numberOf(value: Scalar, unit: UnitExpression): Scalar =
    (value - zeroOf(unit)) / (factorOf(unit) ?: fail(Reason.MissingRate))
