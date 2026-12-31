package net.akazakov.unitcast.evaluator

import net.akazakov.unitcast.evaluator.EvaluationError.Reason
import net.akazakov.unitcast.evaluator.Scalar.Finite
import net.akazakov.unitcast.evaluator.Scalar.Infinite
import net.akazakov.unitcast.parser.core.Fraction
import net.akazakov.unitcast.units.absolute
import java.math.BigInteger

/** A power of a complex number with a larger exponent than this is not exact. */
private val largestExactExponent = BigInteger.valueOf(100)

internal fun Finite.conjugate(): Finite = Finite(real, -imaginary)

internal fun Finite.squareOfSize(): Fraction = real * real + imaginary * imaginary

/** The [size] of a complex number and its [direction] in radians. */
public class PolarForm(public val size: Fraction, public val direction: Fraction)

/** With the digits that a screen needs. */
public fun Finite.polarForm(): PolarForm = context(MachineMath) { PolarForm(modulus(), direction()) }

/** The distance from zero. */
context(_: RealMath)
internal fun Finite.modulus(): Fraction = if (isReal) real.absolute() else root(squareOfSize(), 2)

context(_: RealMath)
internal fun Scalar.size(): Scalar = if (this is Finite) Finite(modulus()) else Infinite.Positive

/**
 * The direction from zero in radians, more than -pi and at most pi. An error of the arithmetic does not turn it round.
 */
context(math: RealMath)
internal fun Finite.direction(): Fraction = with(withoutNoise()) {
    when {
        real.sign == 0 -> math.pi * Fraction.of(imaginary.sign, 2)

        isReal -> if (real.sign < 0) math.pi else Fraction.Zero

        // Both may be too large or too small for the machine, but not their ratio.
        else -> math.of(imaginary / real.absolute()).angleAt(math.of(Fraction.of(real.sign))).rounded()
    }
}

/** The number of this [size] in the [direction]. */
context(math: RealMath)
internal fun fromPolar(size: Fraction, direction: Fraction): Scalar {
    val angle = math.of(withinOneTurn(direction))
    val onCircle = Finite(RealFunction.Cosine(angle).roundedNearZero(), RealFunction.Sine(angle).roundedNearZero())
    return (onCircle * size).withoutNoise()
}

/** The principal value of any power but those of zero and infinity. */
context(math: RealMath)
internal fun complexPower(base: Finite, exponent: Finite): Scalar {
    val whole = exponent.real.numerator.takeIf { exponent.isReal && exponent.real.denominator == BigInteger.ONE }
    if (whole != null && whole.abs() <= largestExactExponent) {
        val power = (1..whole.abs().toInt()).fold(Scalar.One) { product, _ -> product * base }
        return if (whole.signum() < 0) Scalar.One / power else power
    }
    val size = base.modulus()
    val direction = base.direction()
    val growth = power(size, exponent.real) * power(math.e, -exponent.imaginary * direction)
    val turn = exponent.real * direction +
        (if (exponent.isReal) Fraction.Zero else exponent.imaginary * math.logarithm(size).roundedNearZero())
    return fromPolar(growth, turn)
}

/** The natural logarithm of any number. */
context(math: RealMath)
internal fun complexLogarithm(value: Scalar): Scalar = when {
    value.isZero -> Infinite.Negative
    value is Finite -> Finite(math.logarithm(value.modulus()).roundedNearZero(), value.direction())
    value == Infinite.Positive -> value
    else -> fail(Reason.Undefined)
}
