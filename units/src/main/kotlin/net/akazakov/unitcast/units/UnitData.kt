package net.akazakov.unitcast.units

import net.akazakov.unitcast.parser.core.Fraction
import net.akazakov.unitcast.parser.core.Span
import net.akazakov.unitcast.parser.core.catalog.AngleUnits
import net.akazakov.unitcast.parser.core.catalog.CatalogUnit
import net.akazakov.unitcast.parser.core.catalog.Dimension
import net.akazakov.unitcast.parser.core.catalog.UnitCatalog
import net.akazakov.unitcast.parser.core.tree.UnitExpression
import net.akazakov.unitcast.parser.core.tree.UnitFactor
import java.math.BigInteger

/**
 * All units and currencies. The data is in `units.txt` and `currencies.txt`; it is read once, on the first use,
 * and never changes.
 */
public object UnitData {
    private val file = UnitFile(readData("units.txt"))

    /** The codes of all currencies. People expect the first ones when a name is too vague. */
    public val currencies: List<String> = contentLines(readData("currencies.txt")).flatMap { it.split(" ") }
    private val byId = DefinitionBuilder(file.units, currencies).definitions

    /** The unit of the first number of a duration with colons. */
    public val clock: CatalogUnit = unit("hour")

    /** All units of angles without a prefix. A query may leave open which one it means. */
    public val angles: AngleUnits = file.units.filter { it.traits.turning == Turning.Angle }.map { definitionOf(it.id) }
        .let { all ->
            val circular = all.first { it.scale.factor == Fraction.One }.unit
            AngleUnits(all.map { it.unit }, circular) { one, other ->
                definitionOf(one).scale.factor == definitionOf(other).scale.factor
            }
        }

    /** The codes of the currencies without which exchange rates are not complete. */
    public val mainCurrencies: List<String> get() = currencies.take(MAIN)

    private val shiftedDimensions: Set<Dimension> =
        definitions.filter { it.scale.shift.sign != 0 }.map { it.unit.dimension }.toSet()

    /** The units that people use together for one amount. Of the sets of one dimension the first is the usual one. */
    public val sets: List<UnitSet> =
        file.sets.map { UnitSet(it.ids.map(::unit), it.regions) }

    /** Every unit in the order of the files. */
    public val definitions: Collection<UnitDefinition> get() = byId.values

    /** What is known about a [unit]. */
    public fun definitionOf(unit: CatalogUnit): UnitDefinition = definitionOf(unit.id)

    /** What is known about the unit with this [id]. Throws [NoSuchElementException] if there is none. */
    public fun definitionOf(id: String): UnitDefinition =
        byId[id] ?: multipleOf(id.substringBefore(' '), byId.getValue(id.substringAfter(' ')))

    /**
     * Whether nothing of this [dimension] can be below zero in its base unit. If a scale of it starts elsewhere, as °C
     * does, the scale of the base unit starts where the thing itself does.
     */
    public fun hasAbsoluteZero(dimension: Dimension): Boolean = dimension in shiftedDimensions

    /** The unit with this [id]. Throws [NoSuchElementException] if there is none. */
    public fun unit(id: String): CatalogUnit = definitionOf(id).unit

    /**
     * Reads what [key] writes, such as `mile/hour`, `foot^3/minute` or `/day`. The factors never come from a query.
     * Throws
     * [NoSuchElementException] if there is no such unit.
     */
    public fun expression(text: String): UnitExpression = expressionOf(factorsOf(text))

    /** The product of base units that measures a [dimension], whose exponents must be whole numbers. */
    public fun baseUnits(dimension: Dimension): UnitExpression = UnitExpression(
        dimension.exponents.map { (base, exponent) ->
            UnitFactor(baseUnit(Dimension.of(base)), exponent.numerator.intValueExact(), Span(0, 0))
        }.sortedByDescending { it.exponent },
    )

    /** The first unit of size 1, because the files list the most common units first. */
    private fun baseUnit(dimension: Dimension): CatalogUnit = definitions.first { definition ->
        definition.unit.dimension == dimension && definition.scale.factor == Fraction.One &&
            definition.scale.shift.sign == 0
    }.unit

    private fun expressionOf(factors: List<Pair<String, Int>>): UnitExpression =
        UnitExpression(factors.map { (id, exponent) -> UnitFactor(unit(id), exponent, Span(0, 0)) })

    private const val MAIN = 7

    // An absolute path, so it survives when R8 renames the class.
    private fun readData(name: String): String =
        checkNotNull(UnitData::class.java.getResource("/net/akazakov/unitcast/units/$name")) { "missing $name" }
            .readText()
}

/** The product of the dimensions of all factors. */
public fun UnitExpression.dimension(): Dimension = factors.fold(Dimension.None) { product, factor ->
    product * factor.unit.dimension.power(Fraction.of(factor.exponent))
}

/** The same product with the usual length of every unit that has no fixed one. */
public fun UnitExpression.usual(): UnitExpression = UnitExpression(factors.map { it.copy(unit = it.unit.usual) })

/** Ids and exponents, such as `mile/hour`. Two expressions are the same unit if their keys are equal. */
public fun UnitExpression.key(): String {
    val exponents = factors.groupBy({ it.unit.id }, { it.exponent }).mapValues { it.value.sum() }.toSortedMap()
    fun text(id: String, exponent: Int) = if (exponent == 1) id else "$id^$exponent"
    val above = exponents.filterValues { it > 0 }.map { (id, exponent) -> text(id, exponent) }
    val below = exponents.filterValues { it < 0 }.map { (id, exponent) -> "/" + text(id, -exponent) }
    return above.joinToString("*") + below.joinToString("")
}

/** This many of a unit as one, see [CatalogUnit.times]. */
private fun multipleOf(text: String, one: UnitDefinition): UnitDefinition {
    val count = text.toBigInteger()
    return UnitDefinition(
        one.unit.times(count),
        one.scale.times(Fraction.of(count, BigInteger.ONE)),
        one.traits.copy(days = null, months = null),
        // So many of them are written as such: a price for 3 months, and not one for 90 days.
        length = one.length?.let {
            val name = it.besideName.times(count)
            Length(it.days * Fraction.of(count, BigInteger.ONE), name, name, it.note, it.decidedBy)
        },
    )
}
