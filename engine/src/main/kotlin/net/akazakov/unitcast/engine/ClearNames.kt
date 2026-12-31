package net.akazakov.unitcast.engine

import net.akazakov.unitcast.language.LanguageSet
import net.akazakov.unitcast.parser.core.catalog.CatalogUnit
import net.akazakov.unitcast.parser.core.catalog.UnitReading
import net.akazakov.unitcast.parser.core.language.UnitNames
import net.akazakov.unitcast.parser.core.tree.UnitExpression
import net.akazakov.unitcast.units.key
import net.akazakov.unitcast.units.usual

/** Names of units for texts that can be typed again: whatever a user means by a word, they get the same unit. */
internal class ClearNames(private val language: LanguageSet) {
    private val spellings: Map<CatalogUnit, List<String>> by lazy {
        language.shownSpellings.filter { it.writtenAfter && !it.isUnlikely && !it.isPart }
            .mapNotNull { spelling -> unitOf(spelling.reading)?.let { it to spelling.text } }
            .groupBy({ it.first }, { it.second })
    }

    /**
     * The full name of each unit, or, if it is the name of something else to the user, the first of its spellings that
     * is not. [unitsIn] tells the units of a query if this user types it, or `null` if it has no meaning.
     */
    fun of(unitsIn: (String) -> List<UnitExpression>?): UnitNames {
        val meanings = HashMap<String, List<String>?>()

        // In a language that nobody types here, a name has no meaning at all.
        fun meaningOf(name: String) = meanings.getOrPut(name) { unitsIn("1 $name")?.map { it.usual().key() } }
        return UnitNames { unit, place ->
            val name = language.units.nameOf(unit, place)
            val meaning = meaningOf(name)
            if (meaning == null || meaning == listOf(unit.usual.id)) {
                name
            } else {
                spellings[unit].orEmpty().find { meaningOf(it) == listOf(unit.usual.id) } ?: name
            }
        }
    }

    private fun unitOf(reading: UnitReading): CatalogUnit? =
        reading.factors.singleOrNull()?.unit?.takeIf { reading == UnitReading(it) }
}
