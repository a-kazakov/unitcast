package net.akazakov.unitcast.parser.core

import java.math.BigDecimal
import java.math.BigInteger

/** An exact quotient in lowest terms with a positive [denominator]. */
public class Fraction private constructor(public val numerator: BigInteger, public val denominator: BigInteger) {
    /** -1, 0 or 1. */
    public val sign: Int get() = numerator.signum()

    public operator fun plus(other: Fraction): Fraction =
        of(numerator * other.denominator + other.numerator * denominator, denominator * other.denominator)

    public operator fun minus(other: Fraction): Fraction = this + -other

    public operator fun times(other: Fraction): Fraction =
        of(numerator * other.numerator, denominator * other.denominator)

    /** Throws [IllegalArgumentException] if [other] is zero. */
    public operator fun div(other: Fraction): Fraction =
        of(numerator * other.denominator, denominator * other.numerator)

    public operator fun unaryMinus(): Fraction = Fraction(-numerator, denominator)

    /** The same number with a decimal point, or `null` if it would never end. */
    public fun toDecimalOrNull(): BigDecimal? = try {
        numerator.toBigDecimal().divide(denominator.toBigDecimal())
    } catch (_: ArithmeticException) {
        null
    }

    override fun equals(other: Any?): Boolean =
        other is Fraction && numerator == other.numerator && denominator == other.denominator

    override fun hashCode(): Int = 31 * numerator.hashCode() + denominator.hashCode()

    override fun toString(): String =
        if (denominator == BigInteger.ONE) numerator.toString() else "$numerator/$denominator"

    public companion object {
        public val Zero: Fraction = Fraction(BigInteger.ZERO, BigInteger.ONE)
        public val One: Fraction = Fraction(BigInteger.ONE, BigInteger.ONE)

        public fun of(value: Int): Fraction = Fraction(value.toBigInteger(), BigInteger.ONE)

        public fun of(numerator: Int, denominator: Int): Fraction =
            of(numerator.toBigInteger(), denominator.toBigInteger())

        /** Throws [IllegalArgumentException] if [denominator] is zero. */
        public fun of(numerator: BigInteger, denominator: BigInteger): Fraction {
            require(denominator.signum() != 0) { "the denominator is zero" }
            if (denominator == BigInteger.ONE) return Fraction(numerator, denominator)
            val divisor = numerator.gcd(denominator).let { if (denominator.signum() < 0) -it else it }
            return Fraction(numerator / divisor, denominator / divisor)
        }

        public fun of(value: BigDecimal): Fraction = when {
            value.scale() <= 0 -> Fraction(value.toBigIntegerExact(), BigInteger.ONE)
            else -> of(value.unscaledValue(), BigInteger.TEN.pow(value.scale()))
        }
    }
}
