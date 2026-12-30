package net.akazakov.unitcast.units

import net.akazakov.unitcast.parser.core.Fraction
import net.akazakov.unitcast.parser.core.Span
import net.akazakov.unitcast.parser.core.catalog.CatalogUnit
import net.akazakov.unitcast.parser.core.catalog.Dimension
import net.akazakov.unitcast.parser.core.catalog.UnitCatalog
import net.akazakov.unitcast.parser.core.tree.UnitExpression
import net.akazakov.unitcast.parser.core.tree.UnitFactor
import java.math.BigDecimal

/**
 * All units and currencies. The data is in `units.txt` and `currencies.txt`; it is read once, on the first use,
 * and never changes.
 */
public object UnitData {
    private val file = UnitFile(readData("units.txt"))
    private val built = CatalogBuilder(file, CurrencyFile(readData("currencies.txt")))

    /** What the parser needs to know. */
    public val catalog: UnitCatalog =
        UnitCatalog(built.spellings, duration = unit("second").dimension, angle = unit("radian"))

    private val shownForms: Map<String, String> =
        file.compounds.flatMap { line ->
            line.forms.filter { it.isShown }.map { expressionOf(line.factors).key() to it.text }
        }.toMap()

    /**
     * The units that form one amount together, as in `1h30m`, the largest first, each with its symbol there. All have
     * the same dimension.
     */
    public val parts: List<Pair<CatalogUnit, String>> = file.parts.map { (id, symbol) -> unit(id) to symbol }

    /** Every unit in the order of the files. */
    internal val definitions: Collection<UnitDefinition> get() = built.definitions.values

    internal val spellings get() = built.spellings

    /** What is known about a [unit] of the [catalog]. */
    public fun definitionOf(unit: CatalogUnit): UnitDefinition = built.definitions.getValue(unit.id)

    /** The first unit that is this many days long on average, or `null`. */
    public fun averageOf(days: BigDecimal): Average? =
        definitions.firstNotNullOfOrNull { definition -> definition.average?.takeIf { it.days.compareTo(days) == 0 } }

    /** The unit with this [id]. Throws [NoSuchElementException] if there is none. */
    public fun unit(id: String): CatalogUnit = built.definitions.getValue(id).unit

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

    /** The short name of a compound unit, such as `mph`, or `null`. */
    public fun shownAs(expression: UnitExpression): String? = shownForms[expression.key()]

    private fun expressionOf(factors: List<Pair<String, Int>>): UnitExpression =
        UnitExpression(factors.map { (id, exponent) -> UnitFactor(unit(id), exponent, Span(0, 0)) })

    // An absolute path, so it survives when R8 renames the class.
    private fun readData(name: String): String =
        checkNotNull(UnitData::class.java.getResource("/net/akazakov/unitcast/units/$name")) { "missing $name" }
            .readText()
}

/** The product of the dimensions of all factors. */
public fun UnitExpression.dimension(): Dimension = factors.fold(Dimension.None) { product, factor ->
    product * factor.unit.dimension.power(Fraction.of(factor.exponent))
}

/** Ids and exponents, such as `mile/hour`. Two expressions are the same unit if their keys are equal. */
public fun UnitExpression.key(): String {
    val exponents = factors.groupBy({ it.unit.id }, { it.exponent }).mapValues { it.value.sum() }.toSortedMap()
    fun text(id: String, exponent: Int) = if (exponent == 1) id else "$id^$exponent"
    val above = exponents.filterValues { it > 0 }.map { (id, exponent) -> text(id, exponent) }
    val below = exponents.filterValues { it < 0 }.map { (id, exponent) -> "/" + text(id, -exponent) }
    return above.joinToString("*") + below.joinToString("")
}
