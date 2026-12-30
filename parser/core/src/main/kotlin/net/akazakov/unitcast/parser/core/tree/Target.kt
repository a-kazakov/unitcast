package net.akazakov.unitcast.parser.core.tree

import net.akazakov.unitcast.parser.core.AmbiguousWord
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

    /** As the number of seconds after the Unix epoch. */
    public data object Timestamp : Target
}

/** The unit in which a formula continues with a value in this form, or `null` if there is none. */
internal val Target.unit: UnitExpression?
    get() = when (this) {
        is Target.Unit -> expression
        is Target.Units -> expressions.first()
        is Target.Zone, is Target.NumberBase, Target.Percent, Target.Timestamp -> null
    }

/** A time zone and the name under which the parsed line shows it. */
public data class NamedZone(
    val id: ZoneId,
    val name: String,
    /** The word of the query that names the zone, if it could also name another place. */
    val word: AmbiguousWord? = null,
)
