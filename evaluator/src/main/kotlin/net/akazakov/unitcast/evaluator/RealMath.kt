package net.akazakov.unitcast.evaluator

import net.akazakov.unitcast.parser.core.Fraction
import net.akazakov.unitcast.units.absolute
import java.math.BigInteger

/** Longer numbers, such as 1e999999999, would take forever to write out, and nobody could read them. */
internal const val MAX_DIGITS = 5000

/**
 * The arithmetic for everything that is no fraction. [MachineMath] is fast and has the digits that a screen needs,
 * [LongMath] has as many as one asks for. Both round their results, so that the sine of 30° is exactly a half.
 */
internal interface RealMath {
    /** The ratio of a circle's circumference to its diameter. */
    val pi: Fraction

    /** Euler's number. */
    val e: Fraction

    /** The digits of a root that is no fraction. */
    val rootDigits: Int

    /** A power with more bits than this is not exact. */
    val exactBits: Int

    /** The digits of a power that is too long to be exact. */
    val powerDigits: Int

    /** A part of a complex number that is so much smaller than the other one is an error of the arithmetic. */
    val noise: Fraction

    fun of(value: Fraction): Real

    /** The natural logarithm of a positive number of any size. */
    fun logarithm(value: Fraction): Real
}

/** A number of a [RealMath], with more digits than it is sure of. */
internal interface Real {
    operator fun times(other: Real): Real

    operator fun div(other: Real): Real

    operator fun unaryMinus(): Real

    /** The value of the [function] at this number. */
    fun under(function: RealFunction): Real

    /** The angle in radians, more than -pi and at most pi, of the point with this ordinate and this [abscissa]. */
    fun angleAt(abscissa: Real): Real

    /** The degrees of this angle in radians. */
    fun inDegrees(): Real

    /** The number with the digits that are sure. */
    fun rounded(): Fraction

    /** The same for a function whose steps can cancel out, like the sine of 180°: a tiny result is really zero. */
    fun roundedNearZero(): Fraction
}

/** The functions of one real number. Angles are in radians. */
internal enum class RealFunction {
    Exponential,
    Sine,
    Cosine,
    HyperbolicSine,
    HyperbolicCosine,
    HyperbolicTangent,
    ArcSine,
    ArcCosine,
    ArcTangent,

    /** The angle between 0 and pi whose cosine and sine have this ratio. */
    ArcCotangent,
    InverseHyperbolicSine,

    /** Fails if the number is less than 1. */
    InverseHyperbolicCosine,
    InverseHyperbolicTangent,
    ;

    operator fun invoke(value: Real): Real = value.under(this)
}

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
