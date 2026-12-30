package net.akazakov.unitcast.units

import net.akazakov.unitcast.parser.core.Fraction
import java.math.BigDecimal
import java.math.MathContext

/** The ratio of a circle's circumference to its diameter, with 60 digits. */
public val Pi: Fraction = Fraction.of(BigDecimal("3.14159265358979323846264338327950288419716939937510582097494459"))

public operator fun Fraction.compareTo(other: Fraction): Int =
    (numerator * other.denominator).compareTo(other.numerator * denominator)

/** The magnitude without the sign. */
public fun Fraction.absolute(): Fraction = if (sign < 0) -this else this

/** A whole power. Throws [IllegalArgumentException] for a negative power of zero. */
public fun Fraction.pow(exponent: Int): Fraction = when {
    exponent < 0 -> Fraction.One / pow(-exponent)
    else -> Fraction.of(numerator.pow(exponent), denominator.pow(exponent))
}

/** The value rounded to this many significant [digits]. */
public fun Fraction.toDecimal(digits: Int): BigDecimal =
    numerator.toBigDecimal().divide(denominator.toBigDecimal(), MathContext(digits))
