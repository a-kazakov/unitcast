package net.akazakov.unitcast.evaluator

import net.akazakov.unitcast.evaluator.EvaluationError.Reason
import net.akazakov.unitcast.parser.core.Fraction
import net.akazakov.unitcast.units.Pi
import net.akazakov.unitcast.units.absolute
import net.akazakov.unitcast.units.compareTo
import kotlin.math.abs
import kotlin.math.atanh

/** A sine or a cosine below this is zero, and nothing can be divided by it. */
private const val ZERO = 1e-15

private const val HALF_TURN = 180

internal fun real(argument: Measure, function: (Double) -> Double): Measure =
    plain(fromDoubleNearZero(function(argument.value.toDouble())))

/** An angle with fifteen digits in degrees, so that 45° is exactly an eighth of a turn. */
internal fun angle(argument: Measure, function: (Double) -> Double): Measure =
    plain(fromDoubleNearZero(Math.toDegrees(function(argument.value.toDouble()))) * Pi / Fraction.of(HALF_TURN))

/** These functions have a value for every number of the machine, or none, and their steps do not cancel out. */
internal fun hyperbolic(argument: Measure, function: (Double) -> Double): Measure {
    val value = function(argument.value.toDouble())
    return if (value.isNaN()) fail(Reason.OutOfDomain) else plain(fromDouble(value))
}

/** The inverse of the hyperbolic tangent, which never reaches 1. */
internal fun inverseTangent(argument: Measure): Measure =
    if (argument.value.absolute() < Fraction.One) hyperbolic(argument, ::atanh) else fail(Reason.OutOfDomain)

internal fun reciprocal(argument: Measure): Measure =
    if (argument.value.sign == 0) fail(Reason.OutOfDomain) else plain(Fraction.One / argument.value)

/** The same angle without whole turns, which is exact here, but not in the arithmetic of the machine. */
internal fun withinOneTurn(angle: Measure): Measure {
    val turn = Pi * Fraction.of(2)
    return plain(angle.value - floor(angle.value / turn).toFraction() * turn)
}

internal fun Double.over(divisor: Double): Double {
    if (abs(divisor) < ZERO) fail(Reason.OutOfDomain)
    return this / divisor
}

/** The argument of an inverse function, which is between -1 and 1. */
internal fun ratio(argument: Measure): Measure =
    if (argument.value.absolute() > Fraction.One) fail(Reason.OutOfDomain) else argument

internal fun logarithm(argument: Measure, base: Measure): Measure {
    if (argument.value.sign <= 0 || base.value.sign <= 0 || base.value == Fraction.One) fail(Reason.OutOfDomain)
    return plain(fromDoubleNearZero(naturalLogarithm(argument.value) / naturalLogarithm(base.value)))
}
