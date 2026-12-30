package net.akazakov.unitcast.evaluator

import net.akazakov.unitcast.evaluator.EvaluationError.Reason
import net.akazakov.unitcast.parser.core.Fraction
import net.akazakov.unitcast.parser.core.catalog.Dimension
import net.akazakov.unitcast.parser.core.tree.Target
import net.akazakov.unitcast.parser.core.tree.UnitExpression
import net.akazakov.unitcast.units.Conversion
import net.akazakov.unitcast.units.UnitData
import net.akazakov.unitcast.units.dimension

private val duration = UnitData.catalog.duration

/** Turns numbers with units into base units, and changes the unit of an amount. */
internal class Quantities(private val conversion: Conversion) {
    /** How many base units a [unit] is. */
    fun factorOf(unit: UnitExpression): Fraction = conversion.factorOf(unit) ?: fail(Reason.MissingRate)

    fun quantity(magnitude: Fraction, unit: UnitExpression): Measure {
        val zero = conversion.zeroOf(unit)
        val value = magnitude * factorOf(unit) + zero
        val dimension = unit.dimension()
        val span = if (dimension == duration) spanOf(magnitude, unit) ?: CalendarSpan.ofSeconds(value) else null
        return Measure(value, dimension, Target.Unit(unit), zero, span).aboveAbsoluteZero()
    }

    /** The same amount in another form. A value of the inverse dimension becomes its reciprocal. */
    fun convert(value: Measure, target: Target): Measure {
        if (target !is Target.Unit) return Measure(value.value, value.dimension, target)
        val unit = target.expression
        // An unknown rate is an error even if the value does not need it.
        factorOf(unit)
        val turned = value.value * conversion.turnFactor(value.unit, unit)
        val dimension = unit.dimension()
        val zero = conversion.zeroOf(unit)
        return when {
            dimension == value.dimension -> Measure(turned, dimension, target, zero, value.span)
            turned.sign == 0 -> fail(Reason.DivisionByZero)
            else -> Measure(Fraction.One / turned, dimension, target, zero)
        }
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

internal fun percent(hundredths: Fraction): Measure =
    Measure(hundredths / Fraction.of(100), Dimension.None, Target.Percent)
