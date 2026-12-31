package net.akazakov.unitcast.evaluator

import net.akazakov.unitcast.evaluator.EvaluationError.Reason
import net.akazakov.unitcast.evaluator.Scalar.Finite
import net.akazakov.unitcast.evaluator.Scalar.Infinite
import net.akazakov.unitcast.parser.core.Fraction
import net.akazakov.unitcast.units.absolute
import net.akazakov.unitcast.units.compareTo

private const val HALF_TURN = 180

/** Machine arithmetic has infinity too, and the limits of all functions there. */
private val Infinite.real: Real
    get() = MachineReal(if (this == Infinite.Negative) Double.NEGATIVE_INFINITY else Double.POSITIVE_INFINITY)

/** An angle that is rounded in degrees, so 45° is exactly an eighth of a turn. */
context(math: RealMath)
internal fun angle(argument: Measure, function: RealFunction): Measure {
    val value = argument.value
    val radians = function(if (value is Infinite) value.real else math.of(value.real()))
    return plain(radians.inDegrees().roundedNearZero() * math.pi / Fraction.of(HALF_TURN))
}

/** These functions have a value for every number, or fail, and their steps do not cancel out. */
context(math: RealMath)
internal fun hyperbolic(argument: Measure, function: RealFunction): Measure {
    val value = argument.value
    if (value !is Infinite) return plain(function(math.of(value.real())).rounded())
    val limit = (function(value.real) as MachineReal).value
    return if (limit.isInfinite()) plain(infinity(limit.compareTo(0.0))) else plain(MachineReal(limit).rounded())
}

/** The hyperbolic functions are the circular ones for an angle on the other axis. */
context(_: RealMath)
internal fun hyperbolic(argument: Measure, real: RealFunction, complex: (Scalar) -> Scalar): Measure {
    val value = argument.value.withoutNoise()
    return if (value is Finite && !value.isReal) plain(complex(value)) else hyperbolic(argument, real)
}

/** The inverse of the hyperbolic tangent, which reaches 1 only at infinity. */
context(_: RealMath)
internal fun inverseTangent(argument: Measure): Measure {
    val size = argument.value.size()
    return when {
        size == Scalar.One -> plain(infinity(argument.value.sign()))
        lineOfNumbers.compare(size, Scalar.One) > 0 -> fail(Reason.OutOfDomain)
        else -> hyperbolic(argument, RealFunction.InverseHyperbolicTangent)
    }
}

internal fun reciprocal(argument: Measure): Measure = plain(Scalar.One / argument.value)

/** The same angle without whole turns, which is exact here, but not in the functions. */
context(math: RealMath)
internal fun withinOneTurn(angle: Fraction): Fraction {
    val turn = math.pi * Fraction.of(2)
    return angle - floor(angle / turn).toFraction() * turn
}

/** The argument of an inverse function, which is between -1 and 1. */
context(_: RealMath)
internal fun ratio(argument: Measure): Measure =
    if (argument.value.real().absolute() > Fraction.One) fail(Reason.OutOfDomain) else argument

context(math: RealMath)
internal fun logarithm(argument: Measure, base: Measure): Measure {
    if (base.value.isZero || base.value == Scalar.One) fail(Reason.OutOfDomain)
    val number = argument.value.realOrNull()
    val radix = base.value.realOrNull()
    // Only the quotient is rounded: the logarithm of 81 to the base 3 is 4.
    val isOrdinary = number != null && radix != null && number.sign > 0 && radix.sign > 0
    return if (isOrdinary) {
        plain((math.logarithm(number) / math.logarithm(radix)).roundedNearZero())
    } else {
        plain(complexLogarithm(argument.value) / complexLogarithm(base.value))
    }
}
