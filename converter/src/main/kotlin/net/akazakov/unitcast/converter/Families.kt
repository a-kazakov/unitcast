package net.akazakov.unitcast.converter

import net.akazakov.unitcast.parser.core.Fraction
import net.akazakov.unitcast.parser.core.Span
import net.akazakov.unitcast.parser.core.catalog.CatalogUnit
import net.akazakov.unitcast.parser.core.catalog.Dimension
import net.akazakov.unitcast.parser.core.tree.UnitExpression
import net.akazakov.unitcast.parser.core.tree.UnitFactor
import net.akazakov.unitcast.units.UnitData
import net.akazakov.unitcast.units.dimension
import net.akazakov.unitcast.units.key

/** A unit that answers may use. */
internal class Candidate(val unit: UnitExpression) {
    val key: String = unit.key()
    val dimension: Dimension = unit.dimension()

    /** The units that it consists of, without their exponents. */
    val factorUnits: List<CatalogUnit> = unit.factors.map { it.unit }

    /** Their ids. A price for 100 g is one in grams: nobody measures anything else in units of 100 g. */
    val parts: Set<String> = factorUnits.map { it.single.id }.toSet()

    /** Whether it is one unit, or a power of one. */
    val isSingle: Boolean get() = unit.factors.size == 1

    constructor(unit: CatalogUnit) : this(UnitExpression(listOf(UnitFactor(unit, 1, Span(0, 0)))))

    /** Whether both have as many units above the line and as many below it. */
    fun isBuiltLike(other: Candidate): Boolean =
        unit.factors.map { it.exponent > 0 }.sorted() == other.unit.factors.map { it.exponent > 0 }.sorted()

    /** Whether the symbols of the two factors of a [product] are the symbol of this unit. */
    fun isWrittenLike(product: Candidate): Boolean {
        val symbols = product.unit.factors.filter { it.exponent == 1 }.map { symbolOf(it.unit) }
        val symbol = symbolOf(factorUnits.first())
        return symbols.size == 2 && product.unit.factors.size == 2 && dimension == product.dimension &&
            (symbols.joinToString("") == symbol || symbols.reversed().joinToString("") == symbol)
    }

    private fun symbolOf(unit: CatalogUnit): String = UnitData.definitionOf(unit).symbol.one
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

    /**
     * Whether people read this [unit]. A product or a quotient of units is only a step on the way if the family has
     * names for such amounts, but no unit that is built like it: C is read and not A·s, but m/min is, like km/h.
     */
    fun isReadable(unit: Candidate): Boolean =
        unit.isSingle || members.none { it.isSingle } || members.any { it.isBuiltLike(unit) }

    /** The member with a name that is written like the product [unit], as Ah is like A·h, or else the unit itself. */
    fun namedLike(unit: Candidate): Candidate =
        members.find { it.isSingle && !unit.isSingle && it.isWrittenLike(unit) } ?: unit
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

    /** The units that are useful whatever the numbers look like, also in a compound unit. */
    val fixed: List<CatalogUnit> = all.filter { it.isFixed }.flatMap { it.members }.flatMap { it.factorUnits }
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

    /** Whether amounts in units like the one with this [id] are useful whatever the numbers look like. */
    fun isFixed(id: String): Boolean = UnitData.unit(id).let { of(Candidate(it), it.dimension) }?.isFixed == true

    /** Whether people use both units for the same kind of thing. */
    fun areAlike(one: CatalogUnit, other: CatalogUnit): Boolean =
        one.dimension == other.dimension && contains(of(Candidate(one), one.dimension), Candidate(other))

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
