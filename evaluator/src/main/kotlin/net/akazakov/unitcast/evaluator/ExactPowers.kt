package net.akazakov.unitcast.evaluator

import net.akazakov.unitcast.parser.core.Fraction
import java.math.BigInteger

/** The largest exponent computed by repeated multiplying. */
private const val MAX_EXPONENT = 100

/** `null` for a division by zero. */
public operator fun ExactNumber.div(other: ExactNumber): ExactNumber? = other.reciprocal()?.let { this * it }

/** One divided by this number, if it has one or two terms. A root in the denominator moves to the numerator. */
private fun ExactNumber.reciprocal(): ExactNumber? {
    val parts = sizes.map { (product, size) -> ExactNumber.of(product, size) ?: return null }
    return when (parts.size) {
        1 -> sizes.entries.single().let { (product, size) ->
            ExactNumber.of(product.power(Fraction.of(-1)), Fraction.One / size)
        }

        2 -> {
            val (left, right) = parts
            // The product of the sum and the difference has no roots, or fewer.
            val divisor = (left - right)?.let { this * it }?.takeIf { it.sizes.size == 1 }
            divisor?.reciprocal()?.let { (left - right)?.times(it) }
        }

        else -> null
    }
}

/** The real power, or `null` if there is none. */
public fun ExactNumber.power(exponent: Fraction): ExactNumber? = when {
    exponent.denominator == BigInteger.ONE -> wholePower(exponent.numerator)
    this == ExactNumber.Zero -> takeIf { exponent.sign > 0 }
    else -> rootPower(exponent)
}

private fun ExactNumber.wholePower(exponent: BigInteger): ExactNumber? {
    val isZeroToZero = this == ExactNumber.Zero && exponent.signum() == 0
    if (exponent.abs() > MAX_EXPONENT.toBigInteger() || isZeroToZero) return null
    val base = if (exponent.signum() < 0) reciprocal() else this
    return (1..exponent.abs().toInt()).fold<_, ExactNumber?>(ExactNumber.One) { power, _ ->
        base?.let { power?.times(it) }
    }
}

/** A power of one product, whose factors it raises one by one. */
private fun ExactNumber.rootPower(exponent: Fraction): ExactNumber? =
    sizes.entries.singleOrNull()?.takeIf { it.value.sign > 0 }?.let { (product, size) ->
        Irrational.of(size)?.let { ExactNumber.of((it * product).power(exponent)) }
    }
