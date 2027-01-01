package net.akazakov.unitcast.engine

import net.akazakov.unitcast.parser.core.Span
import net.akazakov.unitcast.parser.core.language.UnitNames
import net.akazakov.unitcast.parser.core.language.UnitPlace
import net.akazakov.unitcast.parser.core.tree.UnitExpression
import net.akazakov.unitcast.parser.core.tree.UnitFactor
import net.akazakov.unitcast.units.key
import net.akazakov.unitcast.units.usual

/**
 * Short names of units that mean these units to people in one place. They depend on the place alone, and not on what
 * the user has typed before: a unit keeps its name. Several threads can use them.
 */
internal class LocalSymbols(
    private val text: UnitText,
    /** Full names that mean these units there. */
    private val names: UnitNames,
    /** The units of a query that is typed there, or `null` if it has no meaning. */
    private val unitsIn: (String) -> List<UnitExpression>?,
) {
    private val known = HashMap<Pair<String, String>, Boolean>()

    /**
     * The symbol of a [unit], which may depend on the number at its [place]. If it means something else there, the
     * parts of the unit that cause this have their full names: `US gallons/min`.
     */
    @Synchronized
    fun symbolOf(unit: UnitExpression, place: UnitPlace = UnitPlace.After(null)): String =
        text.symbol(unit, place).takeIf { isClear(it, unit) } ?: text.name(unit, place) { single, placeInUnit ->
            val factor = UnitExpression(listOf(UnitFactor(single, exponent = 1, Span(0, 0))))
            text.symbol(factor, placeInUnit).takeIf { isClear(it, factor) } ?: names.nameOf(single, placeInUnit)
        }

    /** In a language that nobody types there, a name has no meaning at all. */
    private fun isClear(name: String, unit: UnitExpression): Boolean {
        val key = unit.usual().key()
        return known.getOrPut(name to key) {
            unitsIn("1 $name")?.map { it.usual().key() }.let { it == null || it == listOf(key) }
        }
    }
}
