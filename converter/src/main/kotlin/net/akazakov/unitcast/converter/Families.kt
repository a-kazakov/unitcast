package net.akazakov.unitcast.converter

import net.akazakov.unitcast.parser.core.Fraction
import net.akazakov.unitcast.parser.core.catalog.Dimension
import net.akazakov.unitcast.parser.core.tree.UnitExpression
import net.akazakov.unitcast.units.UnitData
import net.akazakov.unitcast.units.dimension
import net.akazakov.unitcast.units.key

/** A unit that answers may use. */
internal class Candidate(val unit: UnitExpression) {
    val key: String = unit.key()
    val dimension: Dimension = unit.dimension()
    val isCurrency: Boolean get() = unit.factors.any { UnitData.definitionOf(it.unit).scale.currency != null }
}

/** Units for the same kind of thing in [columns]: metric, US and other ones. */
internal class Family(
    /** Whether the units keep their order, whatever the numbers look like. */
    val isFixed: Boolean,
    /** Whether only units like the members belong to it, and not everything of their dimension. */
    val isSpecial: Boolean,
    /** From here on a number does not read well any more. */
    val limit: Fraction,
    val columns: List<List<Candidate>>,
) {
    val members: List<Candidate> = columns.flatten()

    fun columnOf(key: String?): Int = columns.indexOfFirst { column -> column.any { it.key == key } }
}

/** The keys of the units that people in this [region] start with, best first. */
public fun startingUnits(region: String): List<String> = Families.startersOf(region)

/** The data files of this module, read once. */
internal object Families {
    private val defaultLimit = Fraction.of(10_000)
    private val clockLimit = Fraction.of(1_000)

    private val all: List<Family> =
        readLines("families.txt").map { line ->
            val fields = line.split("|").map { it.trim() }
            Family(
                isFixed = fields[1] == "fixed",
                isSpecial = fields[1] == "special",
                limit = if (fields[1] == "clock") clockLimit else defaultLimit,
                columns = fields.drop(2).map { column ->
                    column.split(",").filter { it.isNotBlank() }.map { Candidate(UnitData.expression(it.trim())) }
                },
            )
        }

    private val pairs: List<Pair<String, String>> =
        readLines("partners.txt").map { it.substringBefore(' ') to it.substringAfter(' ') }

    private val starters: List<Pair<List<String>, List<String>>> =
        readLines("starters.txt").map { line ->
            val (regions, units) = line.split("|").map { side -> side.split(",").map { it.trim() } }
            regions to units
        }

    /** The currencies that stand for another one in a compound unit. */
    val money: List<Candidate> = all.first { family -> family.members.any { it.isCurrency } }.members
    val time: Family = all.first { family -> family.members.any { it.dimension == UnitData.catalog.duration } }

    /** The family for a [unit], which may be unknown, of this [dimension]. The file explains the choice. */
    fun of(unit: Candidate?, dimension: Dimension): Family? {
        val related = all.filter { family -> family.members.any { it.dimension == dimension } }
        return all.find { it.columnOf(unit?.key) >= 0 }
            ?: related.find { it.hasShapeOf(unit) }
            ?: related.find { !it.isSpecial }
    }

    /**
     * Whether [unit] is listed in the [family] or, if no family lists it, belongs to it all the same. The dimension of
     * a plain number says nothing: hours a day are no angle.
     */
    fun contains(family: Family?, unit: Candidate): Boolean = (family?.columnOf(unit.key) ?: -1) >= 0 ||
        (!unit.dimension.isNone && of(unit, unit.dimension) === family)

    private fun Family.hasShapeOf(unit: Candidate?): Boolean = members.any { member ->
        member.unit.factors.size == unit?.unit?.factors?.size &&
            (member.dimension == unit.dimension || member.dimension == unit.dimension.inverse())
    }

    /** The unit of the other system that people use for the same things, or `null`. */
    fun partnerOf(id: String): String? = pairs.firstNotNullOfOrNull { (left, right) ->
        when (id) {
            left -> right
            right -> left
            else -> null
        }
    }

    fun startersOf(region: String): List<String> =
        starters.first { (regions) -> region in regions || "*" in regions }.second

    // An absolute path, so that it survives when R8 renames the class.
    private fun readLines(name: String): List<String> =
        checkNotNull(Families::class.java.getResource("/net/akazakov/unitcast/converter/$name")) { "missing $name" }
            .readText().lines().filter { it.isNotBlank() && !it.startsWith("#") }
}
