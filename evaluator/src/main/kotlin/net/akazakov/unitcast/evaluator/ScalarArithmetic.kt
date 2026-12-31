package net.akazakov.unitcast.evaluator

import net.akazakov.unitcast.evaluator.EvaluationError.Reason
import net.akazakov.unitcast.evaluator.Scalar.Finite
import net.akazakov.unitcast.evaluator.Scalar.Infinite
import net.akazakov.unitcast.parser.core.Fraction

internal operator fun Scalar.plus(other: Scalar): Scalar = when {
    this is Finite && other is Finite -> Finite(real + other.real, imaginary + other.imaginary)
    this is Infinite && other is Infinite && this != other -> fail(Reason.Undefined)
    else -> if (this is Infinite) this else other
}

internal operator fun Scalar.plus(other: Fraction): Scalar = this + other.toScalar()

internal operator fun Scalar.minus(other: Scalar): Scalar = this + -other

internal operator fun Scalar.minus(other: Fraction): Scalar = this + -other

internal operator fun Scalar.unaryMinus(): Scalar = when (this) {
    is Finite -> Finite(-real, -imaginary)
    is Infinite -> infinity(-sign)
}

internal operator fun Scalar.times(other: Scalar): Scalar = when {
    this !is Finite || other !is Finite -> infiniteProduct(this, other)

    isReal && other.isReal -> Finite(real * other.real)

    else ->
        Finite(
            real * other.real - imaginary * other.imaginary,
            real * other.imaginary + imaginary * other.real,
        )
}

internal operator fun Scalar.times(other: Fraction): Scalar = this * other.toScalar()

/** Nothing determines the sign at a zero of the divisor, which both sides approach. */
internal operator fun Scalar.div(other: Scalar): Scalar = when {
    other.isZero -> if (isZero) fail(Reason.Undefined) else Infinite.Positive
    other is Finite && other.isReal -> this * (Fraction.One / other.real)
    other is Finite -> this * other.conjugate() / other.squareOfSize()
    this is Infinite -> fail(Reason.Undefined)
    else -> Scalar.Zero
}

internal operator fun Scalar.div(other: Fraction): Scalar = this / other.toScalar()

private fun infiniteProduct(left: Scalar, right: Scalar): Scalar {
    val isComplex = listOf(left, right).any { it is Finite && !it.isReal }
    if (isComplex || left.isZero || right.isZero) fail(Reason.Undefined)
    return infinity(left.signOnLine * right.signOnLine)
}

/** The sign of a number that has no imaginary part. */
private val Scalar.signOnLine: Int
    get() = when (this) {
        is Infinite -> sign
        is Finite -> real.sign
    }
