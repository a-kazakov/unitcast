package net.akazakov.unitcast.evaluator

import net.akazakov.unitcast.evaluator.EvaluationError.Reason
import net.akazakov.unitcast.parser.core.Fraction
import java.math.BigInteger

/** The largest number of factors to multiply. The product then has about 9,000 digits. */
private const val MAX_STEPS = 3000

/** The number itself if it is whole. */
internal fun wholeNumber(value: Fraction): BigInteger =
    if (value.denominator == BigInteger.ONE) value.numerator else fail(Reason.OutOfDomain)

private fun countOf(value: Fraction): BigInteger =
    wholeNumber(value).also { if (it.signum() < 0) fail(Reason.OutOfDomain) }

private fun stepsOf(count: BigInteger): Int =
    if (count > MAX_STEPS.toBigInteger()) fail(Reason.TooLarge) else count.toInt()

internal fun factorial(value: Fraction, step: Int = 1): BigInteger {
    val first = countOf(value)
    val distance = step.toBigInteger()
    val steps = stepsOf((first + distance - BigInteger.ONE) / distance)
    return (0 until steps).fold(BigInteger.ONE) { product, index ->
        product * (first - index.toBigInteger() * distance)
    }
}

/** The ways to pick [chosen] of [total] elements in an order; none if there are not enough. */
internal fun permutations(total: Fraction, chosen: Fraction): BigInteger {
    val all = countOf(total)
    val steps = countOf(chosen)
    return if (steps > all) BigInteger.ZERO else fallingProduct(all, stepsOf(steps))
}

/** The ways to pick [chosen] of [total] elements in any order; none if there are not enough. */
internal fun combinations(total: Fraction, chosen: Fraction): BigInteger {
    val all = countOf(total)
    val picked = countOf(chosen)
    if (picked > all) return BigInteger.ZERO
    val steps = stepsOf(picked.min(all - picked))
    return fallingProduct(all, steps) / factorial(Fraction.of(steps))
}

/** [first] × ([first] - 1) × … with this number of [steps]. */
private fun fallingProduct(first: BigInteger, steps: Int): BigInteger =
    (0 until steps).fold(BigInteger.ONE) { product, step -> product * (first - step.toBigInteger()) }

internal fun leastCommonMultiple(left: BigInteger, right: BigInteger): BigInteger =
    if (left.signum() == 0 || right.signum() == 0) BigInteger.ZERO else (left * right).abs() / left.gcd(right)
