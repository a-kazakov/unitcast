package net.akazakov.unitcast.converter

import net.akazakov.unitcast.parser.core.Span
import net.akazakov.unitcast.parser.core.catalog.CatalogUnit
import net.akazakov.unitcast.parser.core.catalog.Dimension
import net.akazakov.unitcast.parser.core.tree.Target
import net.akazakov.unitcast.parser.core.tree.UnitExpression
import net.akazakov.unitcast.parser.core.tree.UnitFactor
import net.akazakov.unitcast.units.UnitData
import net.akazakov.unitcast.units.dimension
import net.akazakov.unitcast.units.key
import net.akazakov.unitcast.units.usual

/** What an amount can be written in: a [unit], or [several] units of one dimension together, the largest first. */
internal class Form(val several: List<UnitExpression>) {
    val unit: UnitExpression = several.first()

    /** All lengths of a unit without a fixed one are the same to the user. */
    val key: String = several.joinToString("+") { it.usual().key() }
    val dimension: Dimension = unit.dimension()
    val isSet: Boolean get() = several.size > 1

    /** Whether it is one unit, or a power of one. */
    val isSingle: Boolean get() = !isSet && unit.factors.size == 1

    /** The units that it consists of, without their exponents. */
    val factorUnits: List<CatalogUnit> get() = unit.factors.map { it.unit }

    constructor(unit: UnitExpression) : this(listOf(unit))
    constructor(unit: CatalogUnit) : this(UnitExpression(listOf(UnitFactor(unit, 1, Span(0, 0)))))
    constructor(key: String) : this(key.split("+").map(UnitData::expression))

    /** Whether both have as many units above the line and as many below it. */
    fun isBuiltLike(other: Form): Boolean =
        unit.factors.map { it.exponent > 0 }.sorted() == other.unit.factors.map { it.exponent > 0 }.sorted()

    /** Whether this unit is named after the two factors of a [product]. */
    fun isNamedAfter(product: Form): Boolean {
        val ids = product.unit.factors.filter { it.exponent == 1 }.map { it.unit.id }
        val id = factorUnits.first().id
        return ids.size == 2 && product.unit.factors.size == 2 && dimension == product.dimension &&
            (ids.joinToString("-") == id || ids.reversed().joinToString("-") == id)
    }

    /** This unit with the [new] one instead of the [old] one: km² for an acre, and 1/km² for 1/acre. */
    fun exchanged(old: UnitFactor, new: UnitFactor): Form = Form(
        UnitExpression(
            unit.factors.map {
                if (it === old) it.copy(unit = new.unit, exponent = old.exponent * new.exponent) else it
            },
        ),
    )

    /** This unit with the [versions] of its factors that the user knows, unless people use both next to each other. */
    fun inVersions(versions: Map<String, String>): Form {
        val known = versions.filterValues { !Families.isListed(it) }
        if (factorsOfAll.none { it.id in known }) return this
        return Form(
            several.map { unit ->
                UnitExpression(unit.factors.map { it.copy(unit = known[it.unit.id]?.let(UnitData::unit) ?: it.unit) })
            },
        )
    }

    private val factorsOfAll: List<CatalogUnit> get() = several.flatMap { it.factors }.map { it.unit }

    /** Whether one is always as many of the [other] ones: rates change, and scales have different zeros. */
    fun hasFixedRatioTo(other: Form): Boolean = currencies() == other.currencies() && zero() == other.zero()

    private fun currencies() =
        unit.factors.mapNotNull { factor -> scaleOf(factor).currency?.let { it to factor.exponent } }.toSet()

    private fun zero() = unit.factors.singleOrNull()?.takeIf { it.exponent == 1 }
        ?.let { scaleOf(it).shift * scaleOf(it).factor }?.takeIf { it.sign != 0 }

    private fun scaleOf(factor: UnitFactor) = UnitData.definitionOf(factor.unit).scale

    /** Whether its numbers say nothing about the unit: rates change, and scales have different zeros. */
    val hasFreeRatio: Boolean
        get() = unit.factors.any { scaleOf(it).currency != null || UnitData.hasAbsoluteZero(it.unit.dimension) }
}

internal fun formOf(target: Target?): Form? = (target as? Target.Unit)?.let { Form(it.expression) }

/** At most two factors, and none of them measures what another one measures too, as in kWh/day. */
internal fun isSimple(unit: UnitExpression): Boolean {
    val bases = unit.factors.flatMap { it.unit.dimension.exponents.keys }
    return unit.factors.size <= 2 && bases.distinct() == bases
}
