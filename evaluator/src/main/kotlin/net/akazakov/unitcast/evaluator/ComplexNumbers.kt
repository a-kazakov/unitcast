package net.akazakov.unitcast.evaluator

import net.akazakov.unitcast.evaluator.EvaluationError.Reason
import net.akazakov.unitcast.evaluator.Scalar.Finite
import net.akazakov.unitcast.evaluator.Scalar.Infinite
import net.akazakov.unitcast.parser.core.Fraction
import net.akazakov.unitcast.units.Pi
import net.akazakov.unitcast.units.absolute
import java.math.BigInteger
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin

/** A power of a complex number with a larger exponent than this is not exact. */
private val largestExactExponent = BigInteger.valueOf(100)

internal fun Finite.conjugate(): Finite = Finite(real, -imaginary)

internal fun Finite.squareOfSize(): Fraction = real * real + imaginary * imaginary

/** The distance from zero. */
public fun Finite.modulus(): Fraction = if (isReal) real.absolute() else root(squareOfSize(), 2)

internal fun Scalar.size(): Scalar = if (this is Finite) Finite(modulus()) else Infinite.Positive

/** The direction from zero in radians, more than -pi and at most pi. An error of the machine does not turn it round. */
public fun Finite.direction(): Fraction = with(withoutNoise()) {
    when {
        real.sign == 0 -> Pi * Fraction.of(imaginary.sign, 2)

        isReal -> if (real.sign < 0) Pi else Fraction.Zero

        // Both may be too large or too small for the machine, but not their ratio.
        else -> fromDouble(atan2((imaginary / real.absolute()).toDouble(), real.sign.toDouble()))
    }
}

/** The number of this [size] in the [direction]. */
internal fun fromPolar(size: Fraction, direction: Fraction): Scalar {
    val angle = withinOneTurn(direction).toDouble()
    return (Finite(fromDoubleNearZero(cos(angle)), fromDoubleNearZero(sin(angle))) * size).withoutNoise()
}

/** The principal value of any power but those of zero and infinity. */
internal fun complexPower(base: Finite, exponent: Finite): Scalar {
    val whole = exponent.real.numerator.takeIf { exponent.isReal && exponent.real.denominator == BigInteger.ONE }
    if (whole != null && whole.abs() <= largestExactExponent) {
        val power = (1..whole.abs().toInt()).fold(Scalar.One) { product, _ -> product * base }
        return if (whole.signum() < 0) Scalar.One / power else power
    }
    val size = base.modulus()
    val direction = base.direction()
    val growth = power(size, exponent.real) * power(EulersNumber, -exponent.imaginary * direction)
    val turn = exponent.real * direction +
        (if (exponent.isReal) Fraction.Zero else exponent.imaginary * fromDoubleNearZero(naturalLogarithm(size)))
    return fromPolar(growth, turn)
}

/** The natural logarithm of any number. */
internal fun complexLogarithm(value: Scalar): Scalar = when {
    value.isZero -> Infinite.Negative

    value is Finite -> {
        Finite(fromDoubleNearZero(naturalLogarithm(value.modulus())), value.direction())
    }

    value == Infinite.Positive -> value

    else -> fail(Reason.Undefined)
}
