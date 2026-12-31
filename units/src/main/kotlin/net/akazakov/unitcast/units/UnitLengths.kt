package net.akazakov.unitcast.units

import net.akazakov.unitcast.parser.core.Fraction
import net.akazakov.unitcast.parser.core.catalog.CatalogUnit

/** The units without a fixed length, such as a month. With each length that people take for it, it is another unit. */
public object UnitLengths {
    private val definitions = UnitData.definitions.filter { it.length != null }
    private val byUsual: Map<CatalogUnit, List<CatalogUnit>> = definitions.map { it.unit }.groupBy { it.usual }

    /** This [unit] with each of its lengths, the usual one first; only itself if its length is fixed. */
    public fun allOf(unit: CatalogUnit): List<CatalogUnit> = byUsual[unit.usual] ?: listOf(unit)

    /** This [unit] and those that have its length too, as a decade follows a year. None if its length is fixed. */
    public fun followersOf(unit: CatalogUnit): List<CatalogUnit> =
        definitions.filter { it.unit == unit || it.length?.decidedBy == unit.id }.map { it.unit }

    /** The first unit that is this many [days] long, or `null`. */
    public fun find(days: Fraction): Length? = definitions.mapNotNull { it.length }.find { it.days == days }
}
