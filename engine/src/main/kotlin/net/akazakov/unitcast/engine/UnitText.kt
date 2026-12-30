package net.akazakov.unitcast.engine

import net.akazakov.unitcast.parser.core.tree.UnitExpression
import net.akazakov.unitcast.parser.core.tree.UnitFactor
import net.akazakov.unitcast.units.UnitData

private val superscripts = "-0123456789".toList().zip("⁻⁰¹²³⁴⁵⁶⁷⁸⁹".toList()).toMap()

/** The short name of a [unit], such as `km/h` or `lb/ft³`. A unit without a symbol is in the [plural][isPlural]. */
internal fun unitText(unit: UnitExpression, isPlural: Boolean): String {
    val (above, below) = unit.factors.partition { it.exponent > 0 }
    val shown = UnitData.shownAs(unit)
    return when {
        shown != null -> shown

        above.isEmpty() -> below.joinToString("·") { power(it, it.exponent, isPlural = false) }

        else ->
            above.joinToString("·") { power(it, it.exponent, isPlural && it === above.last()) } +
                below.joinToString("") { "/" + power(it, -it.exponent, isPlural = false) }
    }
}

private fun power(factor: UnitFactor, exponent: Int, isPlural: Boolean): String {
    val symbol = UnitData.definitionOf(factor.unit).symbol
    return (if (isPlural) symbol.many else symbol.one) + if (exponent == 1) "" else superscript(exponent)
}

private fun superscript(exponent: Int): String = exponent.toString().map { superscripts.getValue(it) }.joinToString("")
