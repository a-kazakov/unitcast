package net.akazakov.unitcast.parser.core.catalog

/**
 * What the parser knows about a unit. It never learns how large the unit is.
 *
 * Units are equal if their [id] is equal.
 */
public class CatalogUnit(
    public val id: String,
    /** The full name after the number one. */
    public val one: String,
    /** The full name after other numbers. */
    public val many: String,
    public val dimension: Dimension,
    /**
     * Position among the units of the same dimension, smaller units first. It says which unit may follow
     * which in a chain of quantities that add up. It is an order, not a conversion factor.
     */
    public val sizeRank: Int,
    /** Set if the unit stands for a quotient of two dimensions. */
    public val rate: RateShape? = null,
) {
    override fun equals(other: Any?): Boolean = other is CatalogUnit && id == other.id

    override fun hashCode(): Int = id.hashCode()

    override fun toString(): String = id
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
