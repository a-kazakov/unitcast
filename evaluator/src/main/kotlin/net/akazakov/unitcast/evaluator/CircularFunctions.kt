package net.akazakov.unitcast.evaluator

import net.akazakov.unitcast.evaluator.EvaluationError.Reason
import net.akazakov.unitcast.evaluator.RealFunction.Cosine
import net.akazakov.unitcast.evaluator.RealFunction.HyperbolicCosine
import net.akazakov.unitcast.evaluator.RealFunction.HyperbolicSine
import net.akazakov.unitcast.evaluator.RealFunction.Sine
import net.akazakov.unitcast.evaluator.Scalar.Finite

/** The sine of an angle in radians. */
context(math: RealMath)
internal fun sine(angle: Scalar): Scalar {
    val (turn, growth) = partsOf(angle)
    if (growth == null) return Finite(Sine(turn).roundedNearZero())
    val imaginary = Cosine(turn) * HyperbolicSine(growth)
    return Finite((Sine(turn) * HyperbolicCosine(growth)).roundedNearZero(), imaginary.roundedNearZero())
}

context(math: RealMath)
internal fun cosine(angle: Scalar): Scalar {
    val (turn, growth) = partsOf(angle)
    if (growth == null) return Finite(Cosine(turn).roundedNearZero())
    val imaginary = -Sine(turn) * HyperbolicSine(growth)
    return Finite((Cosine(turn) * HyperbolicCosine(growth)).roundedNearZero(), imaginary.roundedNearZero())
}

/** The quotient is rounded, and not its parts, so that the tangent of 45° is exactly 1. */
context(math: RealMath)
internal fun tangent(angle: Scalar): Scalar {
    val (turn, growth) = partsOf(angle)
    val divisor = cosine(angle)
    val isOrdinary = growth == null && !divisor.isZero
    return if (isOrdinary) Finite((Sine(turn) / Cosine(turn)).roundedNearZero()) else sine(angle) / divisor
}

/** The parts of an angle, the imaginary one only if there is one. An infinite angle has no direction. */
context(math: RealMath)
private fun partsOf(angle: Scalar): Pair<Real, Real?> = if (angle is Finite) {
    math.of(withinOneTurn(angle.real)) to angle.imaginary.takeIf { it.sign != 0 }?.let(math::of)
} else {
    fail(Reason.Undefined)
}

context(_: RealMath)
internal fun hyperbolicSine(value: Scalar): Scalar = -Scalar.ImaginaryUnit * sine(Scalar.ImaginaryUnit * value)

context(_: RealMath)
internal fun hyperbolicCosine(value: Scalar): Scalar = cosine(Scalar.ImaginaryUnit * value)
