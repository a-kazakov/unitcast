package net.akazakov.unitcast.evaluator

import net.akazakov.unitcast.evaluator.EvaluationError.Reason
import net.akazakov.unitcast.evaluator.Scalar.Finite
import kotlin.math.cos
import kotlin.math.cosh
import kotlin.math.sin
import kotlin.math.sinh

/** The sine of an angle in radians. */
internal fun sine(angle: Scalar): Scalar {
    val (turn, growth) = partsOf(angle)
    if (growth == 0.0) return Finite(fromDoubleNearZero(sin(turn)))
    return Finite(fromDoubleNearZero(sin(turn) * cosh(growth)), fromDoubleNearZero(cos(turn) * sinh(growth)))
}

internal fun cosine(angle: Scalar): Scalar {
    val (turn, growth) = partsOf(angle)
    if (growth == 0.0) return Finite(fromDoubleNearZero(cos(turn)))
    return Finite(fromDoubleNearZero(cos(turn) * cosh(growth)), fromDoubleNearZero(-sin(turn) * sinh(growth)))
}

/** The machine divides before anything is rounded, so that the tangent of 45° is exactly 1. */
internal fun tangent(angle: Scalar): Scalar {
    val (turn, growth) = partsOf(angle)
    val divisor = cosine(angle)
    val isOrdinary = growth == 0.0 && !divisor.isZero
    return if (isOrdinary) Finite(fromDoubleNearZero(sin(turn) / cos(turn))) else sine(angle) / divisor
}

/** The parts of an angle for the machine. An infinite one has no direction. */
private fun partsOf(angle: Scalar): Pair<Double, Double> = if (angle is Finite) {
    withinOneTurn(angle.real).toDouble() to angle.imaginary.toDouble()
} else {
    fail(Reason.Undefined)
}

internal fun hyperbolicSine(value: Scalar): Scalar = -Scalar.ImaginaryUnit * sine(Scalar.ImaginaryUnit * value)

internal fun hyperbolicCosine(value: Scalar): Scalar = cosine(Scalar.ImaginaryUnit * value)
