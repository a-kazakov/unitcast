package net.akazakov.unitcast.evaluator

import net.akazakov.unitcast.parser.core.Fraction
import java.math.BigInteger

/** Nobody reads a number with more terms or longer fractions, and they would take time. */
private const val MAX_TERMS = 8
private const val MAX_BITS = 1000

/**
 * A number without any rounding: a sum of fractions, each times roots of whole numbers and powers of pi and e. An
 * operation returns `null` if its result is not such a number, or a very long one. Two equal numbers have the same
 * [terms].
 */
public class ExactNumber private constructor(internal val sizes: Map<Irrational, Fraction>) {
    /** The products that make up this number; none if it is zero. */
    public val terms: List<Term> get() = sizes.map { (product, size) -> product.times(size) }

    /** This number if it is a fraction. */
    public val fraction: Fraction? get() = shareOf(Irrational.None)

    /** This number divided by pi if that is a fraction. */
    internal val shareOfPi: Fraction? get() = shareOf(Irrational.Pi)

    private fun shareOf(product: Irrational): Fraction? =
        if (sizes.isEmpty()) Fraction.Zero else sizes[product].takeIf { sizes.size == 1 }

    public operator fun plus(other: ExactNumber): ExactNumber? = sumOf(sizes.toList() + other.sizes.toList())

    public operator fun unaryMinus(): ExactNumber = ExactNumber(sizes.mapValues { -it.value })

    public operator fun minus(other: ExactNumber): ExactNumber? = this + -other

    public operator fun times(other: ExactNumber): ExactNumber? {
        val products = sizes.flatMap { (left, size) ->
            other.sizes.map { (right, factor) -> (left * right).simplified(size * factor, MAX_BITS) }
        }
        return products.filterNotNull().takeIf { it.size == products.size }?.let(::sumOf)
    }

    override fun equals(other: Any?): Boolean = other is ExactNumber && sizes == other.sizes

    override fun hashCode(): Int = sizes.hashCode()

    override fun toString(): String = terms.joinToString(" + ").ifEmpty { "0" }

    /** The [size] times the root of this [degree] of the [radicand] times pi and e to their powers. */
    public data class Term(
        val size: Fraction,
        val degree: Int,
        val radicand: BigInteger,
        val powerOfPi: Int,
        val powerOfE: Int,
    )

    public companion object {
        public val Zero: ExactNumber = ExactNumber(emptyMap())
        public val One: ExactNumber = ExactNumber(mapOf(Irrational.None to Fraction.One))
        public val Pi: ExactNumber = ExactNumber(mapOf(Irrational.Pi to Fraction.One))
        public val E: ExactNumber = ExactNumber(mapOf(Irrational.E to Fraction.One))

        public fun of(value: Fraction): ExactNumber =
            if (value.sign == 0) Zero else ExactNumber(mapOf(Irrational.None to value))

        /** The [size] times a [product], or `null` if this is not such a number. */
        internal fun of(product: Irrational, size: Fraction = Fraction.One): ExactNumber? =
            product.simplified(size, MAX_BITS)?.let { sumOf(listOf(it)) }

        private fun sumOf(products: List<Pair<Irrational, Fraction>>): ExactNumber? {
            val sizes = products.groupBy({ it.first }, { it.second })
                .mapValues { (_, sizes) -> sizes.reduce(Fraction::plus) }.filterValues { it.sign != 0 }
            val isLong = sizes.values.any { maxOf(it.numerator.bitLength(), it.denominator.bitLength()) > MAX_BITS }
            return if (sizes.size > MAX_TERMS || isLong) null else ExactNumber(sizes)
        }
    }
}
