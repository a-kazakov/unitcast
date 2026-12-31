package net.akazakov.unitcast.evaluator

import net.akazakov.unitcast.evaluator.EvaluationError.Reason
import net.akazakov.unitcast.parser.core.Fraction
import net.akazakov.unitcast.units.toDecimal
import java.math.BigDecimal
import java.math.BigInteger
import java.math.MathContext
import java.math.RoundingMode
import kotlin.math.ln

/** Digits that a calculation has beyond those of its result, for the errors of its steps. */
private const val GUARD_DIGITS = 25

/** The digits of a double that a logarithm starts from. */
private const val DOUBLE_DIGITS = 14

/** Enough for every power of up to 10,000 digits. */
private const val EXACT_BITS = 40_000

private val halfTurn = BigDecimal(180)
private val two = BigDecimal(2)

/** An arithmetic whose results have this many [digits]. */
internal class LongMath(private val digits: Int) : RealMath {
    private val context = MathContext(digits + GUARD_DIGITS)
    private val fixed = FixedPoint(context)
    private val longPi: BigDecimal by lazy { fixed.decimal(fixed.pi) }

    override val pi: Fraction by lazy { Fraction.of(longPi) }
    override val e: Fraction by lazy { Fraction.of(fixed.decimal(fixed.exponential(fixed.one))) }
    override val rootDigits: Int = context.precision
    override val exactBits: Int = EXACT_BITS
    override val powerDigits: Int = context.precision
    override val noise: Fraction = Fraction.of(BigDecimal.ONE.movePointLeft(digits - 2))

    override fun of(value: Fraction): Real = LongReal(value.toDecimal(context.precision))

    override fun logarithm(value: Fraction): Real = LongReal(logarithm(value.toDecimal(context.precision)))

    private fun squareRoot(value: BigDecimal): BigDecimal = root(Fraction.of(value), 2).toDecimal(context.precision)

    /** e^[value] = 2^n × e^rest, with a rest of at most half the logarithm of 2. */
    private fun exponential(value: BigDecimal): BigDecimal {
        if (value.abs() > BigDecimal(MAX_DIGITS * ln(10.0))) fail(Reason.TooLarge)
        val whole = fixed.of(value)
        val times = nearest(whole, fixed.logarithmOfTwo)
        val rest = fixed.exponential(whole - times * fixed.logarithmOfTwo)
        val shift = times.toInt() - fixed.bits
        return if (shift >= 0) {
            BigDecimal(rest.shiftLeft(shift)).round(context)
        } else {
            BigDecimal(rest).divide(BigDecimal(BigInteger.ONE.shiftLeft(-shift)), context)
        }
    }

    /** Halley's method on the exponential function triples the digits with each step. */
    private fun logarithm(value: BigDecimal): BigDecimal {
        val shift = log2Of(value)
        val rest = scaled(value, -shift)
        var result = fixed.of(BigDecimal(ln(fixed.decimal(rest).toDouble())))
        var sure = DOUBLE_DIGITS
        while (sure < context.precision + GUARD_DIGITS) {
            val power = fixed.exponential(result)
            result += fixed.quotient((rest - power) * bigTwo, rest + power)
            sure *= 3
        }
        return fixed.decimal(result + fixed.logarithmOfTwo * shift.toBigInteger())
    }

    /** About the logarithm to the base 2 of a positive [value], so that value / 2^n is close to 1. */
    private fun log2Of(value: BigDecimal): Int {
        val fraction = Fraction.of(value)
        val guess = fraction.numerator.bitLength() - fraction.denominator.bitLength()
        // Close to 1 on both sides: 0.99 must not become 1.98, or its logarithm would lose digits.
        return if (scaled(value, -guess) > fixed.one * 3.toBigInteger() / bigTwo) guess + 1 else guess
    }

    /** [value] × 2^[shift]. */
    private fun scaled(value: BigDecimal, shift: Int): BigInteger {
        val fraction = Fraction.of(value)
        val places = fixed.bits + shift
        return if (places >= 0) {
            fraction.numerator.shiftLeft(places) / fraction.denominator
        } else {
            fraction.numerator / fraction.denominator.shiftLeft(-places)
        }
    }

    private fun angleOf(ordinate: BigDecimal, abscissa: BigDecimal): BigDecimal {
        val sign = if (ordinate.signum() < 0) -BigDecimal.ONE else BigDecimal.ONE
        if (abscissa.signum() == 0) return sign * longPi.half()
        // A steep angle is counted from the axis, because its tangent may be too long for the fixed point.
        val isSteep = ordinate.abs() > abscissa.abs()
        val ratio = if (isSteep) abscissa.divide(ordinate, context) else ordinate.divide(abscissa, context)
        val angle = fixed.decimal(fixed.arcTangent(fixed.of(ratio)))
        return when {
            isSteep -> sign * longPi.half() - angle
            abscissa.signum() < 0 -> angle + sign * longPi
            else -> angle
        }
    }

    /** The other leg of a right triangle with this [leg] and the hypotenuse 1. */
    private fun otherLeg(leg: BigDecimal): BigDecimal = squareRoot((BigDecimal.ONE - leg) * (BigDecimal.ONE + leg))

    /** The inverse of a hyperbolic function: that of the sine for the [sign] 1, that of the cosine for -1. */
    private fun inverseHyperbolic(value: BigDecimal, sign: Int): BigDecimal {
        val square = value * value + BigDecimal(sign)
        if (square.signum() < 0 || value.signum() < 0) fail(Reason.OutOfDomain)
        return logarithm(value + squareRoot(square))
    }

    private fun BigDecimal.half(): BigDecimal = divide(two, context)

    private inner class LongReal(private val value: BigDecimal) : Real {
        override fun times(other: Real): Real = LongReal(value.multiply(other.decimal, context))

        override fun div(other: Real): Real = LongReal(value.divide(other.decimal, context))

        override fun unaryMinus(): Real = LongReal(-value)

        override fun under(function: RealFunction): Real = LongReal(
            when (function) {
                RealFunction.Exponential -> exponential(value)

                RealFunction.Sine -> fixed.decimal(fixed.sineAndCosine(fixed.of(value)).first)

                RealFunction.Cosine -> fixed.decimal(fixed.sineAndCosine(fixed.of(value)).second)

                RealFunction.HyperbolicSine -> (exponential(value) - exponential(-value)).half()

                RealFunction.HyperbolicCosine -> (exponential(value) + exponential(-value)).half()

                RealFunction.HyperbolicTangent -> {
                    val (growth, decay) = exponential(value) to exponential(-value)
                    (growth - decay).divide(growth + decay, context)
                }

                RealFunction.ArcSine -> angleOf(value, otherLeg(value))

                RealFunction.ArcCosine -> angleOf(otherLeg(value), value)

                RealFunction.ArcTangent -> angleOf(value, BigDecimal.ONE)

                RealFunction.ArcCotangent -> angleOf(BigDecimal.ONE, value)

                // Of the magnitude, because the root and a negative number would cancel out.
                RealFunction.InverseHyperbolicSine ->
                    inverseHyperbolic(value.abs(), sign = 1) * BigDecimal(value.signum())

                RealFunction.InverseHyperbolicCosine -> inverseHyperbolic(value, sign = -1)

                RealFunction.InverseHyperbolicTangent ->
                    logarithm((BigDecimal.ONE + value).divide(BigDecimal.ONE - value, context)).half()
            },
        )

        override fun angleAt(abscissa: Real): Real = LongReal(angleOf(value, abscissa.decimal))

        override fun inDegrees(): Real = LongReal((value * halfTurn).divide(longPi, context))

        override fun rounded(): Fraction = Fraction.of(value.round(MathContext(digits)))

        override fun roundedNearZero(): Fraction =
            if (value.setScale(digits, RoundingMode.HALF_EVEN).signum() == 0) Fraction.Zero else rounded()

        private val Real.decimal: BigDecimal get() = (this as LongReal).value
    }
}
