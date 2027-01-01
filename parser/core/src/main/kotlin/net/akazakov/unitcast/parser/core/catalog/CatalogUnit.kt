package net.akazakov.unitcast.parser.core.catalog

import net.akazakov.unitcast.parser.core.Fraction
import java.math.BigInteger

/**
 * What the parser knows about a unit. It never learns how large the unit is, and its names belong to the languages.
 *
 * Units are equal if their [id] is equal.
 */
public class CatalogUnit(
    public val id: String,
    public val dimension: Dimension,
    /**
     * Position among the units of the same dimension, smaller units first. It says which unit may follow
     * which in a chain of quantities that add up. It is an order, not a conversion factor.
     */
    public val sizeRank: Int,
    /** Set if the unit stands for a quotient of two dimensions. */
    public val rate: RateShape? = null,
    /**
     * What the size of the unit depends on, if it is not fixed. Units with different standards have no constant ratio,
     * so their [sizeRank] says nothing and they do not add up in a chain.
     */
    public val standard: String? = null,
    /** The smaller unit that a number without a unit has directly after this one, or `null`. */
    public val part: CatalogUnit? = null,
    /** Whether its zero is just a point on a scale, so that twice an amount of it has no meaning. */
    public val hasArbitraryZero: Boolean = false,
    /** Set if the name of the unit has to state how long it is. */
    public val statedLength: StatedLength? = null,
    /** How many of the [single] unit this one is. */
    public val count: BigInteger = BigInteger.ONE,
    /** Whether it counts things, as a dozen does, and measures nothing. */
    public val isCounted: Boolean = false,
    private val multipleOf: CatalogUnit? = null,
    private val variantOf: CatalogUnit? = null,
) {
    /** This unit, or the one that it is with another length. Both have the same names and the same [sizeRank]. */
    public val usual: CatalogUnit get() = variantOf ?: this

    /** The unit itself, or for a multiple such as 100 blips the unit that it counts. */
    public val single: CatalogUnit get() = multipleOf ?: this

    public val isSingle: Boolean get() = multipleOf == null

    /** So many of this unit as one, for a rate such as one for each 100 blips. */
    public fun times(count: BigInteger): CatalogUnit = CatalogUnit(
        "$count $id",
        dimension,
        sizeRank,
        standard = standard,
        statedLength = statedLength,
        count = count,
        isCounted = isCounted,
        multipleOf = this,
        variantOf = variantOf?.times(count),
    )

    /** The same unit with a name that states its [length]. */
    public fun stating(length: StatedLength): CatalogUnit = CatalogUnit(
        id,
        dimension,
        sizeRank,
        rate,
        standard,
        part,
        hasArbitraryZero,
        length,
        count,
        isCounted,
        multipleOf,
        variantOf,
    )

    /** The same unit with another length, which makes it one of its own with this [id]. */
    public fun variant(id: String): CatalogUnit =
        CatalogUnit(id, dimension, sizeRank, rate, standard, part, hasArbitraryZero, variantOf = this)

    override fun equals(other: Any?): Boolean = other is CatalogUnit && id == other.id

    override fun hashCode(): Int = id.hashCode()

    override fun toString(): String = id
}

/** The length that is taken for a unit without a fixed one: this [number] of a [unit]. */
public class StatedLength(
    public val number: Fraction,
    public val unit: CatalogUnit,
    /** Whether the length stands instead of the usual name, and not in parentheses after it. */
    public val isWholeName: Boolean,
    /** What the length is written as a part of: 12 for a twelfth, as in `365/12`, and 1 for a plain number. */
    public val divisor: BigInteger = BigInteger.ONE,
) {
    /** Whether the number is written as a quotient. */
    public val isQuotient: Boolean get() = divisor != BigInteger.ONE
}

/** The quotient that a unit stands for. */
public data class RateShape(
    val numerator: Dimension,
    val denominator: Dimension,
    /**
     * `true` if the name of the unit is itself written as a quotient, so that a word can cancel its
     * denominator as if it stood in the text. `false` if the quotient is only implied by the unit.
     */
    val written: Boolean,
)
