package net.akazakov.unitcast.evaluator

import net.akazakov.unitcast.parser.core.Fraction
import java.math.BigDecimal
import java.math.BigInteger
import java.math.MathContext
import java.math.RoundingMode
import kotlin.math.ceil
import kotlin.math.log2

/** Bits beyond those of the result, for the many steps of one function. */
private const val GUARD_BITS = 32

/** What the halving of an angle leaves is at most a tenth, so its series is short. */
private const val HALVINGS = 3

internal val bigTwo: BigInteger = BigInteger.valueOf(2)

/** Whole numbers of 2^-[bits], and the series that all functions come from. */
internal class FixedPoint(private val context: MathContext) {
    val bits: Int = ceil(context.precision * log2(10.0)).toInt() + GUARD_BITS
    val one: BigInteger = BigInteger.ONE.shiftLeft(bits)

    /** 16 × arctan(1/5) - 4 × arctan(1/239), by Machin. */
    val pi: BigInteger by lazy {
        partSeries(5, sign = -1) * 16.toBigInteger() - partSeries(239, sign = -1) * 4.toBigInteger()
    }

    /** The natural logarithm of 2, from those of 27/25, 4802/4800 and 8750/8748. */
    val logarithmOfTwo: BigInteger by lazy {
        partSeries(26, sign = 1) * 18.toBigInteger() - partSeries(4801, sign = 1) * bigTwo +
            partSeries(8749, sign = 1) * 8.toBigInteger()
    }

    fun of(value: BigDecimal): BigInteger = (value * BigDecimal(one)).setScale(0, RoundingMode.HALF_EVEN).toBigInteger()

    fun decimal(fixed: BigInteger): BigDecimal = BigDecimal(fixed).divide(BigDecimal(one), context)

    fun quotient(left: BigInteger, right: BigInteger): BigInteger = left.shiftLeft(bits) / right

    private fun product(left: BigInteger, right: BigInteger): BigInteger = (left * right).shiftRight(bits)

    /** The square root of a number that is not negative. */
    private fun squareRoot(value: BigInteger): BigInteger = wholeRoot(value.shiftLeft(bits), 2)

    /** 1/x ± 1/3x³ + 1/5x⁵ ± … for a [part] x: the arctangent of 1/x, or with a positive [sign] the hyperbolic one. */
    private fun partSeries(part: Int, sign: Int): BigInteger {
        val square = (sign * part * part).toBigInteger()
        var power = one / part.toBigInteger()
        var sum = power
        var index = 3
        while (power.signum() != 0) {
            power /= square
            sum += power / index.toBigInteger()
            index += 2
        }
        return sum
    }

    /** e^[value] of a small number. */
    fun exponential(value: BigInteger): BigInteger = series(value, step = 1, sign = 1)

    /**
     * The sum of x^n/n! over every [step]th n from [first], each term with the [sign] of the last one or the other:
     * the exponential function, or, every second term with alternating signs, the sine and the cosine.
     */
    private fun series(value: BigInteger, step: Int, sign: Int, first: Int = 0): BigInteger {
        var term = if (first == 0) one else value
        val factor = if (step == 1) value else product(value, value) * sign.toBigInteger()
        var sum = term
        var index = first
        while (term.signum() != 0 && term != -BigInteger.ONE) {
            val divisor = (1..step).fold(1L) { product, next -> product * (index + next) }
            term = product(term, factor) / divisor.toBigInteger()
            sum += term
            index += step
        }
        return sum
    }

    /** The sine and the cosine of an [angle], from that of the distance to the nearest quarter of a turn. */
    fun sineAndCosine(angle: BigInteger): Pair<BigInteger, BigInteger> {
        val quarters = nearest(angle, pi / bigTwo)
        val rest = angle - quarters * pi / bigTwo
        val sine = series(rest, step = 2, sign = -1, first = 1)
        val cosine = series(rest, step = 2, sign = -1)
        return when (quarters.mod(4.toBigInteger()).toInt()) {
            0 -> sine to cosine
            1 -> cosine to -sine
            2 -> -sine to -cosine
            else -> -cosine to sine
        }
    }

    /** The arctangent of a [value] between -1 and 1 = 2 × that of value / (1 + √(1 + value²)). */
    fun arcTangent(value: BigInteger): BigInteger {
        val part = (1..HALVINGS).fold(value) { part, _ ->
            quotient(part, one + squareRoot(one + product(part, part)))
        }
        val square = -product(part, part)
        var power = part
        var sum = part
        var index = 3
        while (power.signum() != 0 && power != -BigInteger.ONE) {
            power = product(power, square)
            sum += power / index.toBigInteger()
            index += 2
        }
        return sum.shiftLeft(HALVINGS)
    }
}

/** How many times [part] goes into [whole], rounded to the nearest number. */
internal fun nearest(whole: BigInteger, part: BigInteger): BigInteger =
    floor(Fraction.of(whole * bigTwo + part, part * bigTwo))
