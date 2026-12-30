package net.akazakov.unitcast.units

import net.akazakov.unitcast.parser.core.Fraction
import net.akazakov.unitcast.parser.core.catalog.CatalogUnit

/** What the evaluator and the converter know about a [unit]. */
public class UnitDefinition(
    public val unit: CatalogUnit,
    public val symbol: UnitSymbol,
    public val scale: Scale,
    public val traits: Traits,
)

/** How answers write a unit after the number one and after other numbers: a symbol, or the full name. */
public class UnitSymbol(public val one: String, public val many: String)

/** The size of a unit. An amount x of it is (x + [shift]) × [factor] base units. */
public class Scale(
    public val factor: Fraction,
    /** Zero, unless the scale has its own zero, like that of a thermometer. */
    public val shift: Fraction,
    /** Code of the currency that [factor] is a multiple of, or `null`. */
    public val currency: String?,
)

/** Properties of a unit beyond its size. */
public class Traits(
    public val turning: Turning?,
    /** Length in whole days of the calendar, or `null`. */
    public val days: Int?,
    /** Length in whole months of the calendar, or `null`. */
    public val months: Int?,
)

/**
 * How a unit measures a turn. Neither kind has a dimension. A full turn is one [Cycle], but 2π as an [Angle], so a
 * conversion from one to the other needs that factor.
 */
public enum class Turning { Angle, Cycle }
