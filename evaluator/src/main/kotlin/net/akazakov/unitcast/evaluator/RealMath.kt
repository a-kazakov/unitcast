package net.akazakov.unitcast.evaluator

import net.akazakov.unitcast.evaluator.EvaluationError.Reason
import net.akazakov.unitcast.parser.core.Fraction
import net.akazakov.unitcast.units.absolute
import net.akazakov.unitcast.units.toDecimal
import java.math.BigDecimal
import java.math.BigInteger
import java.math.MathContext
import java.math.RoundingMode
import kotlin.math.abs
import kotlin.math.ln

/** Euler's number with 60 digits. */
internal val EulersNumber: Fraction =
    Fraction.of(BigDecimal("2.71828182845904523536028747135266249775724709369995957496696763"))

/** Longer numbers, such as 1e999999999, would take forever to write out, and nobody could read them. */
internal const val MAX_DIGITS = 5000

private const val WORKING_DIGITS = 40

/** Digits of a double that are not noise. */
private val doubleDigits = MathContext(15)

internal fun Fraction.toDouble(): Double = toDecimal(WORKING_DIGITS).toDouble()

internal fun BigInteger.toFraction(): Fraction = Fraction.of(this, BigInteger.ONE)

/** The largest whole number that is not greater. */
internal fun floor(value: Fraction): BigInteger {
    val (quotient, remainder) = value.numerator.divideAndRemainder(value.denominator)
    return if (remainder.signum() < 0) quotient - BigInteger.ONE else quotient
}

/** The whole number without the digits after the point. */
internal fun truncate(value: Fraction): BigInteger = value.numerator / value.denominator

/** The nearest whole number; a half goes away from zero. */
internal fun roundHalfAway(value: Fraction): BigInteger {
    val rounded = floor(value.absolute() + Fraction.of(1, 2))
    return if (value.sign < 0) -rounded else rounded
}

/** The result of a function of the machine with the digits that it is sure of. */
internal fun fromDouble(value: Double): Fraction =
    if (value.isFinite()) Fraction.of(BigDecimal(value).round(doubleDigits)) else fail(Reason.TooLarge)

/** The same for a function whose steps can cancel out, like the sine of 180°: a tiny result is really zero. */
internal fun fromDoubleNearZero(value: Double): Fraction {
    // It comes from a number that is too large for the machine, times zero.
    if (value.isNaN()) fail(Reason.TooLarge)
    val places = BigDecimal.valueOf(value.coerceIn(-1.0, 1.0)).setScale(doubleDigits.precision, RoundingMode.HALF_EVEN)
    return if (places.signum() == 0) Fraction.Zero else fromDouble(value)
}

/** The natural logarithm of a positive number of any size. */
internal fun naturalLogarithm(value: Fraction): Double {
    val double = value.toDouble()
    return when {
        double.isFinite() && double > MIN_NORMAL -> ln(double)
        else -> logarithm(value.numerator) - logarithm(value.denominator)
    }
}

private const val MIN_NORMAL = 1e-300

private fun logarithm(value: BigInteger): Double {
    val shift = maxOf(0, value.bitLength() - 1000)
    return ln(value.shiftRight(shift).toDouble()) + shift * ln(2.0)
}
