package net.akazakov.unitcast.parser.core.catalog

import net.akazakov.unitcast.parser.core.Fraction

/** One independent kind of measurement. The parser only compares the [id]. */
@JvmInline
public value class BaseDimension(public val id: String)

/**
 * A product of powers of base dimensions. Two values can be added if their dimensions are equal.
 *
 * Exponents are fractions because a root is allowed at every step of a calculation.
 */
public class Dimension(exponents: Map<BaseDimension, Fraction>) {
    /** The exponents that are not zero. */
    public val exponents: Map<BaseDimension, Fraction> = exponents.filterValues { it.sign != 0 }

    /** Whether this is the dimension of a plain number. */
    public val isNone: Boolean get() = exponents.isEmpty()

    /** Whether this is one base dimension and no product. */
    internal val isBase: Boolean get() = exponents.values.singleOrNull() == Fraction.One

    private val hash = this.exponents.hashCode()

    public operator fun times(other: Dimension): Dimension = when {
        isNone -> other
        other.isNone -> this
        else -> Dimension(combine(other) { left, right -> left + right })
    }

    public operator fun div(other: Dimension): Dimension =
        if (other.isNone) this else Dimension(combine(other) { left, right -> left - right })

    public fun power(exponent: Fraction): Dimension =
        if (exponent == Fraction.One) this else Dimension(exponents.mapValues { it.value * exponent })

    /** The dimension of one divided by a value of this dimension. */
    public fun inverse(): Dimension = power(-Fraction.One)

    private fun combine(other: Dimension, operation: (Fraction, Fraction) -> Fraction): Map<BaseDimension, Fraction> =
        (exponents.keys + other.exponents.keys).associateWith { base ->
            operation(exponents[base] ?: Fraction.Zero, other.exponents[base] ?: Fraction.Zero)
        }

    override fun equals(other: Any?): Boolean =
        this === other || (other is Dimension && hash == other.hash && exponents == other.exponents)

    override fun hashCode(): Int = hash

    override fun toString(): String = exponents.entries.map { "${it.key.id}^${it.value}" }.sorted().joinToString(" ")

    public companion object {
        /** The dimension of a plain number. */
        public val None: Dimension = Dimension(emptyMap())

        public fun of(base: BaseDimension): Dimension = Dimension(mapOf(base to Fraction.One))
    }
}
