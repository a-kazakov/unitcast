package net.akazakov.unitcast.engine

import net.akazakov.unitcast.parser.core.catalog.CatalogUnit
import net.akazakov.unitcast.parser.core.tree.UnitExpression
import net.akazakov.unitcast.parser.core.tree.UnitFactor
import net.akazakov.unitcast.units.UnitData

private val superscripts = "-0123456789".toList().zip("⁻⁰¹²³⁴⁵⁶⁷⁸⁹".toList()).toMap()

/** The short name of a [unit], such as `km/h` or `lb/ft³`. A unit without a symbol is in the [plural][isPlural]. */
internal fun unitText(unit: UnitExpression, isPlural: Boolean): String = UnitData.shownAs(unit)
    ?: written(unit, isPlural) { UnitData.definitionOf(it).symbol.run { UnitName(one, many) } }

/** The full name of a [unit], such as `kilometers/hour`. */
internal fun unitName(unit: UnitExpression, isPlural: Boolean = true): String =
    written(unit, isPlural) { UnitName(it.one, it.many) }

private class UnitName(val one: String, val many: String)

private fun written(unit: UnitExpression, isPlural: Boolean, nameOf: (CatalogUnit) -> UnitName): String {
    fun power(factor: UnitFactor, exponent: Int, isPlural: Boolean): String {
        val name = nameOf(factor.unit)
        return (if (isPlural) name.many else name.one) + if (exponent == 1) "" else superscript(exponent)
    }

    val (above, below) = unit.factors.partition { it.exponent > 0 }
    return if (above.isEmpty()) {
        below.joinToString("·") { power(it, it.exponent, isPlural = false) }
    } else {
        above.joinToString("·") { power(it, it.exponent, isPlural && it === above.last()) } +
            below.joinToString("") { "/" + power(it, -it.exponent, isPlural = false) }
    }
}

private fun superscript(exponent: Int): String = exponent.toString().map { superscripts.getValue(it) }.joinToString("")
