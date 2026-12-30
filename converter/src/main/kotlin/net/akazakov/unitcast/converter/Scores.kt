package net.akazakov.unitcast.converter

import net.akazakov.unitcast.parser.core.catalog.CatalogUnit
import net.akazakov.unitcast.units.UnitData
import net.akazakov.unitcast.units.UnitSet

/** How much the user uses each unit and each set. A use of a compound unit counts for its parts as well. */
internal class Scores(private val favourites: Map<String, Double>) {
    private val whole = (favourites - UnitData.sets.map { it.key }.toSet())
        .map { (key, score) -> Candidate(UnitData.expression(key)) to score }
    private val ofParts: Map<String, Double> = whole.flatMap { (unit, score) -> unit.parts.map { it to score } }
        .groupBy({ it.first }, { it.second }).mapValues { (_, scores) -> scores.sum() }

    /** The units that the user uses, alone or in a compound unit. */
    val parts: List<CatalogUnit> = ofParts.keys.map(UnitData::unit)

    /** The same and the compound units themselves. */
    val units: List<Candidate> = (parts.map(::Candidate) + whole.map { it.first }).distinctBy { it.key }

    fun isLiked(part: String): Boolean = part in ofParts

    /** The average for these [parts] of a unit, so that a unit with more of them has no advantage. */
    fun of(parts: Set<String>): Double = parts.sumOf { ofParts[it] ?: 0.0 } / parts.size

    /** Whether the user uses all units of the [set]. */
    fun isLiked(set: UnitSet): Boolean = set.units.all { isLiked(it.id) }

    /** How much the user uses all units of the [set] together. */
    fun of(set: UnitSet): Double = favourites[set.key] ?: 0.0
}
