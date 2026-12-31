package net.akazakov.unitcast.evaluator

import net.akazakov.unitcast.evaluator.EvaluationError.Reason
import net.akazakov.unitcast.parser.core.Fraction
import net.akazakov.unitcast.parser.core.catalog.Dimension
import net.akazakov.unitcast.parser.core.tree.Target
import net.akazakov.unitcast.parser.core.tree.UnitExpression
import net.akazakov.unitcast.units.Conversion
import net.akazakov.unitcast.units.UnitData
import net.akazakov.unitcast.units.dimension

/** The operations on quantities. */
internal class Arithmetic(private val conversion: Conversion) {
    /**
     * The right operand of a sum of temperatures is a step: 20 °C + 5 °C is 25 °C, wherever the zero of the
     * scale is.
     */
    context(_: RealMath)
    fun sum(left: Measure, right: Measure): Measure = combine(left, step(right, left))

    context(_: RealMath)
    fun difference(left: Measure, right: Measure): Measure = combine(left, negate(step(right, left)))

    private fun step(right: Measure, left: Measure): Measure =
        Measure(turned(right, left) - right.zero, right.dimension, right.source, span = right.span)

    /** The value of [operand] as [reference] counts turns, so that both can be compared. */
    fun turned(operand: Measure, reference: Measure): Scalar =
        operand.value * conversion.turnFactor(operand.unit, reference.unit)

    context(_: RealMath)
    private fun combine(left: Measure, step: Measure): Measure {
        if (left.isLogarithmic) fail(Reason.OutOfDomain)
        val isLeftSilent = left.source == null || left.source == Target.Percent
        val source = if (isLeftSilent) step.source else left.source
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
            right.isPlain -> right.value.realOrNull()?.let { left.span?.times(it) }
            left.isPlain -> left.value.realOrNull()?.let { right.span?.times(it) }
            else -> null
        }
        return result(factor(left) * factor(right), dimension, unitOfProduct(left, right, 1, dimension), span)
    }

    fun quotient(left: Measure, right: Measure): Measure {
        val dimension = left.dimension / right.dimension
        val part = right.value.realOrNull()?.takeIf { right.isPlain && it.sign != 0 }
        val span = part?.let { left.span?.times(Fraction.One / it) }
        return result(factor(left) / factor(right), dimension, unitOfProduct(left, right, -1, dimension), span)
    }

    context(_: RealMath)
    fun power(base: Measure, exponent: Scalar): Measure {
        requireOwnZero(base)
        val value = power(base.value, exponent)
        if (base.isPlain) return plain(value)
        // The dimension of the result needs an ordinary number.
        val size = exponent.real()
        return result(value, base.dimension.power(size), base.unit?.raisedTo(size))
    }

    context(_: RealMath)
    fun rootOf(operand: Measure, degree: Int): Measure {
        requireOwnZero(operand)
        val exponent = Fraction.of(1, degree)
        return result(root(operand.value, degree), operand.dimension.power(exponent), operand.unit?.raisedTo(exponent))
    }

    /** An amount of [unit]. Degrees that come out of a product are a step, which a scale counts from its zero. */
    private fun result(
        value: Scalar,
        dimension: Dimension,
        unit: UnitExpression?,
        span: CalendarSpan? = null,
    ): Measure {
        val zero = unit?.let(conversion::zeroOf) ?: Fraction.Zero
        return Measure(value + zero, dimension, unit?.let { Target.Unit(it) }, zero, span, isStep = true)
    }
}

private val Measure.isPlain: Boolean get() = dimension.isNone && unit == null

/** 60 dB and 60 dB are neither 120 dB nor, for every quantity, 63 dB. */
private val Measure.isLogarithmic: Boolean
    get() = unit?.factors.orEmpty().any { UnitData.definitionOf(it.unit).traits.isLogarithmic }

context(_: RealMath)
internal fun Measure.aboveAbsoluteZero(): Measure =
    if (UnitData.hasAbsoluteZero(dimension) && value.sign() < 0) fail(Reason.OutOfDomain) else this

/** What [operand] is worth in a product. */
private fun factor(operand: Measure): Scalar {
    if (operand.isStep) return operand.value - operand.zero
    requireOwnZero(operand)
    return operand.value
}

/** Twice 20 °C has no meaning, because the zero of the scale is arbitrary. */
private fun requireOwnZero(operand: Measure) {
    if (operand.zero.sign != 0) fail(Reason.OutOfDomain)
}
