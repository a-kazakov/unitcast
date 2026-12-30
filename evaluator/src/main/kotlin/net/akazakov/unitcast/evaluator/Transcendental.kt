package net.akazakov.unitcast.evaluator

import net.akazakov.unitcast.evaluator.EvaluationError.Reason
import net.akazakov.unitcast.evaluator.Scalar.Finite
import net.akazakov.unitcast.evaluator.Scalar.Infinite
import net.akazakov.unitcast.parser.core.Fraction
import net.akazakov.unitcast.units.Pi
import net.akazakov.unitcast.units.absolute
import net.akazakov.unitcast.units.compareTo
import kotlin.math.atanh

private const val HALF_TURN = 180

/** The arithmetic of the machine knows infinity too. */
private fun Scalar.toDouble(): Double = if (this is Infinite) sign() * Double.POSITIVE_INFINITY else real().toDouble()

/** An angle with fifteen digits in degrees, so that 45° is exactly an eighth of a turn. */
internal fun angle(argument: Measure, function: (Double) -> Double): Measure {
    val degrees = fromDoubleNearZero(Math.toDegrees(function(argument.value.toDouble())))
    return plain(degrees * Pi / Fraction.of(HALF_TURN))
}

/** These functions have a value for every number of the machine, or none, and their steps do not cancel out. */
internal fun hyperbolic(argument: Measure, function: (Double) -> Double): Measure {
    val value = function(argument.value.toDouble())
    return when {
        value.isNaN() -> fail(Reason.OutOfDomain)
        value.isInfinite() && argument.value is Infinite -> plain(infinity(value.compareTo(0.0)))
        else -> plain(fromDouble(value))
    }
}

/** The hyperbolic functions are the circular ones for an angle on the other axis. */
internal fun hyperbolic(argument: Measure, real: (Double) -> Double, complex: (Scalar) -> Scalar): Measure {
    val value = argument.value.withoutNoise()
    return if (value is Finite && !value.isReal) plain(complex(value)) else hyperbolic(argument, real)
}

/** The inverse of the hyperbolic tangent, which only infinity brings to 1. */
internal fun inverseTangent(argument: Measure): Measure {
    val size = argument.value.size()
    return when {
        size == Scalar.One -> plain(infinity(argument.value.sign()))
        lineOfNumbers.compare(size, Scalar.One) > 0 -> fail(Reason.OutOfDomain)
        else -> hyperbolic(argument, ::atanh)
    }
}

internal fun reciprocal(argument: Measure): Measure = plain(Scalar.One / argument.value)

/** The same angle without whole turns, which is exact here, but not in the arithmetic of the machine. */
internal fun withinOneTurn(angle: Fraction): Fraction {
    val turn = Pi * Fraction.of(2)
    return angle - floor(angle / turn).toFraction() * turn
}

/** The argument of an inverse function, which is between -1 and 1. */
internal fun ratio(argument: Measure): Measure =
    if (argument.value.real().absolute() > Fraction.One) fail(Reason.OutOfDomain) else argument

internal fun logarithm(argument: Measure, base: Measure): Measure {
    if (base.value.isZero || base.value == Scalar.One) fail(Reason.OutOfDomain)
    val number = argument.value.realOrNull()
    val radix = base.value.realOrNull()
    // The machine divides more exactly than it rounds: the logarithm of 81 to the base 3 is 4.
    val isOrdinary = number != null && radix != null && number.sign > 0 && radix.sign > 0
    return if (isOrdinary) {
        plain(fromDoubleNearZero(naturalLogarithm(number) / naturalLogarithm(radix)))
    } else {
        plain(complexLogarithm(argument.value) / complexLogarithm(base.value))
    }
}
