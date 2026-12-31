package net.akazakov.unitcast.evaluator

import net.akazakov.unitcast.evaluator.EvaluationError.Reason
import net.akazakov.unitcast.evaluator.Scalar.Finite
import net.akazakov.unitcast.evaluator.Scalar.Infinite
import net.akazakov.unitcast.parser.core.Fraction
import java.math.BigInteger

/** Raises [base] to any power. A complex result is the principal value. */
context(_: RealMath)
internal fun power(base: Scalar, exponent: Scalar): Scalar =
    principalPower(base.withoutNoise(), exponent.withoutNoise())

context(_: RealMath)
private fun principalPower(base: Scalar, exponent: Scalar): Scalar = when (exponent) {
    is Infinite -> infinitePower(base, exponent)

    is Finite -> when (base) {
        is Infinite -> powerOfInfinity(base, exponent)

        is Finite if base.isZero -> powerOfZero(exponent)

        is Finite if base.isReal && exponent.isReal && isRealPower(base.real, exponent.real) ->
            Finite(power(base.real, exponent.real))

        is Finite -> complexPower(base, exponent)
    }
}

private fun isRealPower(base: Fraction, exponent: Fraction): Boolean =
    base.sign > 0 || exponent.denominator == BigInteger.ONE

private fun powerOfZero(exponent: Finite): Scalar = when (exponent.real.sign) {
    1 -> Scalar.Zero
    -1 -> Infinite.Positive
    else -> fail(Reason.OutOfDomain)
}

/** The limit for an exponent that grows. */
context(_: RealMath)
private fun infinitePower(base: Scalar, exponent: Infinite): Scalar {
    val growth = if (base is Infinite) 1 else lineOfNumbers.compare(base.size(), Scalar.One)
    return when {
        growth == 0 -> fail(Reason.Undefined)
        growth * exponent.sign() < 0 -> Scalar.Zero
        base.sign() < 0 -> fail(Reason.Undefined)
        else -> Infinite.Positive
    }
}

context(_: RealMath)
private fun powerOfInfinity(base: Infinite, exponent: Finite): Scalar {
    val size = exponent.real()
    return when {
        size.sign == 0 -> fail(Reason.Undefined)
        size.sign < 0 -> Scalar.Zero
        base == Infinite.Positive -> base
        size.denominator != BigInteger.ONE -> fail(Reason.Undefined)
        else -> infinity(if (size.numerator.testBit(0)) -1 else 1)
    }
}

/** The root of this [degree]: the real one if there is one, or else the principal value. */
context(math: RealMath)
internal fun root(value: Scalar, degree: Int): Scalar {
    val isOdd = degree % 2 == 1
    val real = value.withoutNoise().realOrNull()
    return when {
        real != null && real.sign >= 0 -> Finite(root(real, degree))
        real != null && isOdd -> Finite(-root(-real, degree))
        real != null -> fromPolar(root(-real, degree), math.pi / Fraction.of(degree))
        value == Infinite.Negative && isOdd -> value
        else -> power(value, Finite(Fraction.of(1, degree)))
    }
}
