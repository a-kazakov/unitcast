package net.akazakov.unitcast.units

import net.akazakov.unitcast.parser.core.catalog.CatalogUnit
import net.akazakov.unitcast.parser.core.tree.UnitExpression

/** [units] of one dimension that people use together for one amount, as in `5 ft 3 in`, the largest first. */
public class UnitSet(
    public val units: List<CatalogUnit>,
    /** How this set writes some of its units, by their ids. The others have their usual symbols. */
    public val symbols: Map<String, String>,
    /** Whether there are no spaces between the numbers and the symbols. */
    public val isJoined: Boolean,
    /** Where people use this set, preferring it over another one of its dimension; everywhere if there are none. */
    public val regions: Set<String>,
) {
    /** Identifies the set among the units that a user uses. It is not the key of a unit. */
    public val key: String = units.joinToString("+") { it.id }
}

/** The set that several [units] belong to, or `null`. */
public fun unitSetOf(units: List<UnitExpression>): UnitSet? {
    val keys = units.map { it.key() }
    return UnitData.sets.takeIf { units.size > 1 }?.find { set -> set.units.map { it.id }.containsAll(keys) }
}
