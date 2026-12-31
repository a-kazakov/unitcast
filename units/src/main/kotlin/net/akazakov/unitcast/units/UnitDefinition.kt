package net.akazakov.unitcast.units

import net.akazakov.unitcast.parser.core.Fraction
import net.akazakov.unitcast.parser.core.catalog.CatalogUnit

/** What the evaluator and the converter know about a [unit]. */
public class UnitDefinition(
    public val unit: CatalogUnit,
    public val scale: Scale,
    public val traits: Traits,
    /** The prefixes that it takes; none if it has one. */
    public val prefixes: List<Prefix> = emptyList(),
    /** Set for a unit without a fixed length, such as a month. */
    public val length: Length? = null,
)

/**
 * The length of a unit that has no fixed one, which every calculation without a date uses. The unit with another length
 * is another unit. The parsed line states the length: both forms are the same unit with a name that contains it.
 */
public class Length(
    /** An exact number of days. */
    public val days: Fraction,
    /** Named by its length, for the query. */
    public val alone: CatalogUnit,
    /** With its length in parentheses, for the unit of an answer. */
    public val besideName: CatalogUnit,
    /** What the length is, a key for the languages, if it is more than a number of days. */
    public val note: String?,
    /** The id of the unit that decides about it: that of a year for a decade, and else its own. */
    public val decidedBy: String,
)

/**
 * The size of a unit. An amount x of it is (x + [shift]) × [factor] base units. The factor is [withoutPi] × pi to the
 * [powerOfPi], which is 0 for nearly all units.
 */
public class Scale(
    private val withoutPi: Fraction,
    private val powerOfPi: Int,
    /** Zero, unless the scale has its own zero, like that of a thermometer. */
    public val shift: Fraction,
    /** Code of the currency that [factor] is a multiple of, or `null`. */
    public val currency: String?,
) {
    /** With as many digits of pi as a screen needs. */
    public val factor: Fraction = factorWith(Pi)

    /** The scale of this many units, which has no zero of its own. */
    internal fun times(count: Fraction): Scale = Scale(withoutPi * count, powerOfPi, Fraction.Zero, currency)

    /** The factor for a [pi] with another number of digits. */
    internal fun factorWith(pi: Fraction): Fraction = if (powerOfPi == 0) withoutPi else withoutPi * pi.pow(powerOfPi)
}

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
