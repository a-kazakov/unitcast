package net.akazakov.unitcast.units

import net.akazakov.unitcast.parser.core.Fraction
import net.akazakov.unitcast.parser.core.catalog.CatalogUnit
import java.math.BigDecimal

/** What the evaluator and the converter know about a [unit]. */
public class UnitDefinition(
    public val unit: CatalogUnit,
    public val symbol: UnitSymbol,
    public val scale: Scale,
    public val traits: Traits,
    /** Set for a unit whose length depends on the calendar, such as a month. */
    public val average: Average? = null,
)

/**
 * The average length of a unit that has no fixed one, which every calculation without a date uses. The parsed line
 * states it: both units are the same unit under a name that contains the length, and the catalog knows these names.
 */
public class Average(
    /** An exact number of days. */
    public val days: BigDecimal,
    /** Named by its length, for the place after a slash. */
    public val divisor: CatalogUnit,
    /** With its length in parentheses, for the unit of an answer. */
    public val target: CatalogUnit,
)

/** How answers write a unit after the number one and after other numbers: a symbol, or the full name. */
public class UnitSymbol(
    public val one: String,
    public val many: String,
    /** The sign that it has only after an amount of a larger unit, or `null`. Alone, the sign means something else. */
    public val asPart: String? = null,
)

/** The size of a unit. An amount x of it is (x + [shift]) × [factor] base units. */
public class Scale(
    public val factor: Fraction,
    /** Zero, unless the scale has its own zero, like that of a thermometer. */
    public val shift: Fraction,
    /** Code of the currency that [factor] is a multiple of, or `null`. */
    public val currency: String?,
)

/** Properties of a unit beyond its size. */
public data class Traits(
    public val turning: Turning?,
    /** Length in whole days of the calendar, or `null`. */
    public val days: Int?,
    /** Length in whole months of the calendar, or `null`. */
    public val months: Int?,
    /** Whether the unit counts on a logarithmic scale, so that two amounts of it have no simple sum. */
    public val isLogarithmic: Boolean = false,
)

/**
 * How a unit measures a turn. Neither kind has a dimension. A full turn is one [Cycle], but 2π as an [Angle], so a
 * conversion from one to the other needs that factor.
 */
public enum class Turning { Angle, Cycle }
