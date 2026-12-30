package net.akazakov.unitcast.evaluator

import net.akazakov.unitcast.evaluator.EvaluationError.Reason
import net.akazakov.unitcast.parser.core.Fraction
import net.akazakov.unitcast.units.absolute
import net.akazakov.unitcast.units.pow
import net.akazakov.unitcast.units.toDecimal
import java.math.BigDecimal
import java.math.BigInteger
import java.math.MathContext
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.ln

private val two = BigInteger.valueOf(2)

/** A power with more bits than this is not exact. */
private const val MAX_BITS = 20_000.0
private val powerDigits = MathContext(50)

/** The limit of [BigDecimal.pow]. */
private val maxExponent = BigInteger.valueOf(999_999_999)

private const val ROOT_DIGITS = 40

/** Raises [base] to any power. The case of a zero base and an exponent that is not positive is up to the caller. */
internal fun power(base: Fraction, exponent: Fraction): Fraction = when {
    exponent.denominator == BigInteger.ONE -> wholePower(base, exponent.numerator)

    base.sign < 0 -> fail(Reason.OutOfDomain)

    exponent.denominator == two -> root(wholePower(base, exponent.numerator), 2)

    base.sign == 0 -> base

    else -> fromDouble(exp(naturalLogarithm(base) * exponent.toDouble())).also { power ->
        // The result is too small for the machine, but it is not zero.
        if (power.sign == 0) fail(Reason.TooLarge)
    }
}

private fun wholePower(base: Fraction, exponent: BigInteger): Fraction {
    val bits = maxOf(base.numerator.bitLength(), base.denominator.bitLength()).toLong()
    val isShort = bits <= 1 || bits * abs(exponent.toDouble()) <= MAX_BITS
    return when {
        base == Fraction.One || base.sign == 0 -> base
        exponent.bitLength() < Int.SIZE_BITS && isShort -> base.pow(exponent.toInt())
        else -> longPower(base, exponent)
    }
}

/** A power that is too long to be exact, such as e^100, with fifty digits. */
private fun longPower(base: Fraction, exponent: BigInteger): Fraction {
    val size = base.absolute()
    val digits = abs(naturalLogarithm(size) * exponent.toDouble() / ln(10.0))
    if (digits > MAX_DIGITS || exponent.abs() > maxExponent) fail(Reason.TooLarge)
    val power = Fraction.of(size.toDecimal(powerDigits.precision).pow(exponent.abs().toInt(), powerDigits))
    val signed = if (base.sign < 0 && exponent.testBit(0)) -power else power
    return if (exponent.signum() < 0) Fraction.One / signed else signed
}

/** The root of this [degree] of a number that is not negative: exact if possible, otherwise with 40 digits. */
internal fun root(value: Fraction, degree: Int): Fraction {
    val numerator = wholeRoot(value.numerator, degree)
    val denominator = wholeRoot(value.denominator, degree)
    if (numerator.pow(degree) == value.numerator && denominator.pow(degree) == value.denominator) {
        return Fraction.of(numerator, denominator)
    }
    // A small number needs more places after the point for the same number of digits.
    val zeros = maxOf(0, (value.denominator.bitLength() - value.numerator.bitLength()) / (3 * degree) + 1)
    val scale = BigInteger.TEN.pow(ROOT_DIGITS + zeros)
    return Fraction.of(wholeRoot(value.numerator * scale.pow(degree) / value.denominator, degree), scale)
}

/** The whole part of a root, by Newton's method from above. */
private fun wholeRoot(value: BigInteger, degree: Int): BigInteger {
    if (value.signum() == 0) return value
    val degrees = degree.toBigInteger()
    var root = BigInteger.ONE.shiftLeft(value.bitLength() / degree + 1)
    var next = root
    do {
        root = next
        next = (root * (degrees - BigInteger.ONE) + value / root.pow(degree - 1)) / degrees
    } while (next < root)
    return root
}
