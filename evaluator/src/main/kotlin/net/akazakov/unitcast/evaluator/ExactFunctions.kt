package net.akazakov.unitcast.evaluator

import net.akazakov.unitcast.parser.core.Fraction
import net.akazakov.unitcast.parser.core.tree.MathFunction

private val half = Fraction.of(1, 2)

/**
 * The definitions of the functions that have an exact value for some numbers that are not fractions, or return such.
 */
internal val exactFunctions: Map<MathFunction, (List<ExactNumber>) -> ExactNumber?> = mapOf(
    MathFunction.SquareRoot to { it.first().power(half) },
    MathFunction.CubeRoot to { cubeRoot(it.first()) },
    MathFunction.AnyRoot to { (value, degree) -> degree.reciprocalFraction()?.let { value.power(it) } },
    MathFunction.Exponential to { it.first().fraction?.let(ExactNumber.E::power) },
    MathFunction.Power to { (base, exponent) -> exponent.fraction?.let { base.power(it) } },
    MathFunction.Sum to ::sum,
    MathFunction.Average to ::mean,
    MathFunction.Hypotenuse to { sides -> sumOfSquares(sides)?.power(half) },
    MathFunction.StandardDeviation to { variance(it)?.power(half) },
    MathFunction.Sine to { sine(it.first()) },
    MathFunction.Cosine to { cosine(it.first()) },
    MathFunction.Tangent to { tangent(it.first()) },
    MathFunction.Cotangent to { (angle) -> cosine(angle)?.dividedBy(sine(angle)) },
    MathFunction.Secant to { ExactNumber.One.dividedBy(cosine(it.first())) },
    MathFunction.Cosecant to { ExactNumber.One.dividedBy(sine(it.first())) },
    MathFunction.ArcSine to { arcSine(it.first()) },
    MathFunction.ArcCosine to { arcCosine(it.first()) },
    MathFunction.ArcTangent to { arcTangent(it.first()) },
    MathFunction.ArcCotangent to { arcTangent(it.first())?.let { angle -> rightAngle - angle } },
    MathFunction.ArcSecant to { ExactNumber.One.dividedBy(it.first())?.let(::arcCosine) },
    MathFunction.ArcCosecant to { ExactNumber.One.dividedBy(it.first())?.let(::arcSine) },
)

internal fun ExactNumber.dividedBy(other: ExactNumber?): ExactNumber? = other?.let { this / it }

private fun ExactNumber.reciprocalFraction(): Fraction? = fraction?.takeIf { it.sign != 0 }?.let { Fraction.One / it }

/** A negative number has a real one. */
private fun cubeRoot(value: ExactNumber): ExactNumber? {
    val third = Fraction.of(1, 3)
    return value.power(third) ?: (-value).power(third)?.let { -it }
}

private fun sum(values: List<ExactNumber>): ExactNumber? =
    values.fold<_, ExactNumber?>(ExactNumber.Zero) { sum, value -> sum?.plus(value) }

private fun mean(values: List<ExactNumber>): ExactNumber? =
    sum(values)?.times(ExactNumber.of(Fraction.of(1, values.size)))

private fun sumOfSquares(values: List<ExactNumber>): ExactNumber? = sum(values.map { it * it ?: return null })

private fun variance(values: List<ExactNumber>): ExactNumber? {
    val mean = mean(values)?.takeIf { values.size > 1 } ?: return null
    val distances = values.mapNotNull { it - mean }.takeIf { it.size == values.size }
    return distances?.let { sumOfSquares(it) }?.times(ExactNumber.of(Fraction.of(1, values.size - 1)))
}
