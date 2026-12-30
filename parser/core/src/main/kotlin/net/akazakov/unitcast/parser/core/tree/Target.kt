package net.akazakov.unitcast.parser.core.tree

import net.akazakov.unitcast.parser.core.AmbiguousWord
import java.time.ZoneId

/** The form in which a query asks for its answer. */
public sealed interface Target {
    /** In these units. Their dimension is that of the value, or exactly its inverse. */
    public data class Unit(val expression: UnitExpression) : Target

    /** As a local time in this zone. */
    public data class Zone(val zone: NamedZone) : Target

    /** As a number of hundredths. */
    public data object Percent : Target

    /** As digits in the base [radix], from 2 to 36. */
    public data class NumberBase(val radix: Int) : Target

    /** As the number of seconds after the Unix epoch. */
    public data object Timestamp : Target
}

/** A time zone and the name under which the parsed line shows it. */
public data class NamedZone(
    val id: ZoneId,
    val name: String,
    /** The word of the query that names the zone, if it could also name another place. */
    val word: AmbiguousWord? = null,
)
