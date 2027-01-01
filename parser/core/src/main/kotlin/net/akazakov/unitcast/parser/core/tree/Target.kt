package net.akazakov.unitcast.parser.core.tree

import net.akazakov.unitcast.parser.core.AmbiguousWord
import net.akazakov.unitcast.parser.core.Fraction
import net.akazakov.unitcast.parser.core.Span
import net.akazakov.unitcast.parser.core.catalog.CatalogUnit
import net.akazakov.unitcast.parser.core.catalog.Dimension
import net.akazakov.unitcast.parser.core.catalog.Reading
import net.akazakov.unitcast.parser.core.catalog.UnitReading
import java.time.ZoneId

/** The form in which a query asks for its answer. */
public sealed interface Target {
    /** In these units. Their dimension is that of the value, or exactly its inverse. */
    public data class Unit(val expression: UnitExpression) : Target

    /**
     * As a whole number of each of these units, and what is left in the smallest one. They have one dimension and stand
     * in the order of the query, and none appears twice.
     */
    public data class Units(val expressions: List<UnitExpression>) : Target

    /** As a local time in this zone. */
    public data class Zone(val zone: NamedZone) : Target

    /** As a number of hundredths. */
    public data object Percent : Target

    /** As digits in the base [radix], from 2 to 36. */
    public data class NumberBase(val radix: Int) : Target

    /** In a notation that does not represent a number base. */
    public data class Written(val notation: Notation) : Target

    /** As the number of seconds after the Unix epoch. */
    public data object Timestamp : Target

    /** As the day on the calendar, with its weekday name: the one that it is in this [zone], if there is one. */
    public data class Day(val zone: NamedZone? = null) : Target
}

/** A way to write a number that is not by its digits in some base. */
public enum class Notation { Roman, Fraction }

/**
 * The same target with the reading [new] instead of [old] for the word at [span], or `null` if this could change more
 * than the unit: only a unit of the same dimension fits wherever the other one does.
 */
public fun Target.exchanged(span: Span, old: Reading, new: Reading): Target? {
    val isAlike = old is UnitReading && new is UnitReading && old.dimension == new.dimension && old.count == new.count
    if (!isAlike) return null
    return when (this) {
        is Target.Unit -> expression.exchanged(span, old, new)?.let(Target::Unit)

        // Units that stand together have to fit each other, and only another length of the same one surely does.
        is Target.Units -> if (old.hasSameUnitsAs(new)) {
            Target.Units(expressions.map { it.exchanged(span, old, new) ?: it })
        } else {
            null
        }

        is Target.Zone, is Target.Day -> null

        is Target.NumberBase, is Target.Written, Target.Percent, Target.Timestamp -> null
    }
}

private fun UnitExpression.exchanged(span: Span, old: UnitReading, new: UnitReading): UnitExpression? {
    val first = factors.find { it.span == span } ?: return null
    val sign = first.exponent / old.factors.first().exponent
    val exchanged = new.factors.map { UnitFactor(it.unit.countedLike(first.unit), it.exponent * sign, span) }
    val before = factors.takeWhile { it !== first }
    val after = factors.drop(before.size).filter { it.span != span }
    return UnitExpression(before + exchanged + after)
}

/** Whether the units are the same but for their length. */
private fun UnitReading.hasSameUnitsAs(other: UnitReading): Boolean =
    factors.map { it.unit.usual to it.exponent } == other.factors.map { it.unit.usual to it.exponent }

/** After `blips/100 zorks`, a zork can be another unit too, but it is still 100 of them. */
private fun CatalogUnit.countedLike(other: CatalogUnit): CatalogUnit = if (other.isSingle) this else times(other.count)

private val UnitReading.dimension: Dimension
    get() = factors.fold(Dimension.None) { all, factor ->
        all * factor.unit.dimension.power(Fraction.of(factor.exponent))
    }

/** The unit in which a formula continues with a value in this form, or `null` if there is none. */
internal val Target.unit: UnitExpression?
    get() = when (this) {
        is Target.Unit -> expression
        is Target.Units -> expressions.first()
        is Target.Zone, is Target.Day -> null
        is Target.NumberBase, is Target.Written, Target.Percent, Target.Timestamp -> null
    }

/** The place whose clocks or calendar the answer shows, or `null` if the query names none. */
public val Target.place: NamedZone?
    get() = when (this) {
        is Target.Zone -> zone
        is Target.Day -> zone
        else -> null
    }

/** A time zone and the name under which the parsed line shows it. */
public data class NamedZone(
    val id: ZoneId,
    val name: String,
    /** The word of the query that names the zone, if it could also name another place. */
    val word: AmbiguousWord? = null,
)
