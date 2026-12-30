package net.akazakov.unitcast.evaluator

import net.akazakov.unitcast.evaluator.EvaluationError.Reason
import net.akazakov.unitcast.parser.core.Fraction
import net.akazakov.unitcast.parser.core.catalog.Dimension
import net.akazakov.unitcast.parser.core.tree.Target
import net.akazakov.unitcast.parser.core.tree.UnitExpression
import net.akazakov.unitcast.units.Conversion
import net.akazakov.unitcast.units.UnitData
import net.akazakov.unitcast.units.dimension

private const val DOLLAR = "USD"
private val dollar = UnitData.unit(DOLLAR)
private val temperature = UnitData.unit("kelvin").dimension

/** The operations on quantities. */
internal class Arithmetic(private val conversion: Conversion) {
    /**
     * The right operand of a sum of temperatures is a step: 20 °C + 5 °C is 25 °C, wherever the zero of the
     * scale is.
     */
    fun sum(left: Measure, right: Measure): Measure = combine(left, step(right, left))

    fun difference(left: Measure, right: Measure): Measure = combine(left, negate(step(right, left)))

    private fun step(right: Measure, left: Measure): Measure =
        Measure(turned(right, left) - right.zero, right.dimension, right.source, span = right.span)

    /** The value of [operand] as [reference] counts turns, so that both can be compared. */
    fun turned(operand: Measure, reference: Measure): Fraction =
        operand.value * conversion.turnFactor(operand.unit, reference.unit)

    private fun combine(left: Measure, step: Measure): Measure {
        val isLeftSilent = left.source == null || left.source == Target.Percent
        val source = if (isLeftSilent || isDollarAmong(left, step)) step.source else left.source
        val span = if (left.span == null || step.span == null) null else left.span + step.span
        return Measure(left.value + step.value, left.dimension, source, left.zero, span).aboveAbsoluteZero()
    }

    fun negate(operand: Measure): Measure {
        requireOwnZero(operand)
        return Measure(-operand.value, operand.dimension, operand.source, span = operand.span?.unaryMinus())
    }

    fun product(left: Measure, right: Measure): Measure {
        val dimension = left.dimension * right.dimension
        val span = when {
            right.isPlain -> left.span?.times(right.value)
            left.isPlain -> right.span?.times(left.value)
            else -> null
        }
        return result(factor(left) * factor(right), dimension, unitOfProduct(left, right, 1, dimension), span)
    }

    fun quotient(left: Measure, right: Measure): Measure {
        val divisor = factor(right)
        if (divisor.sign == 0) fail(Reason.DivisionByZero)
        val dimension = left.dimension / right.dimension
        val span = if (right.isPlain) left.span?.times(Fraction.One / right.value) else null
        return result(factor(left) / divisor, dimension, unitOfProduct(left, right, -1, dimension), span)
    }

    fun power(base: Measure, exponent: Fraction): Measure {
        requireOwnZero(base)
        if (base.value.sign == 0 && exponent.sign == 0) fail(Reason.OutOfDomain)
        if (base.value.sign == 0 && exponent.sign < 0) fail(Reason.DivisionByZero)
        return result(power(base.value, exponent), base.dimension.power(exponent), base.unit?.raisedTo(exponent))
    }

    fun rootOf(operand: Measure, degree: Int): Measure {
        requireOwnZero(operand)
        val isNegative = operand.value.sign < 0
        if (isNegative && degree % 2 == 0) fail(Reason.OutOfDomain)
        val value = if (isNegative) -root(-operand.value, degree) else root(operand.value, degree)
        val exponent = Fraction.of(1, degree)
        return result(value, operand.dimension.power(exponent), operand.unit?.raisedTo(exponent))
    }

    /** An amount of [unit]. Degrees that come out of a product are a step, which a scale counts from its zero. */
    private fun result(
        value: Fraction,
        dimension: Dimension,
        unit: UnitExpression?,
        span: CalendarSpan? = null,
    ): Measure {
        val zero = unit?.let(conversion::zeroOf) ?: Fraction.Zero
        return Measure(value + zero, dimension, unit?.let { Target.Unit(it) }, zero, span, isStep = true)
    }
}

/** A sum of several currencies is in dollars if they are among them, on either side. */
private fun isDollarAmong(left: Measure, right: Measure): Boolean =
    right.unit?.factors.orEmpty().any { it.unit == dollar } &&
        left.unit?.factors.orEmpty().any { UnitData.definitionOf(it.unit).scale.currency !in setOf(null, DOLLAR) }

private val Measure.isPlain: Boolean get() = dimension.isNone && unit == null

internal fun Measure.aboveAbsoluteZero(): Measure =
    if (dimension == temperature && value.sign < 0) fail(Reason.OutOfDomain) else this

/** What [operand] is worth in a product. */
private fun factor(operand: Measure): Fraction {
    if (operand.isStep) return operand.value - operand.zero
    requireOwnZero(operand)
    return operand.value
}

/** Twice 20 °C has no meaning, because the zero of the scale is arbitrary. */
private fun requireOwnZero(operand: Measure) {
    if (operand.zero.sign != 0) fail(Reason.OutOfDomain)
}
