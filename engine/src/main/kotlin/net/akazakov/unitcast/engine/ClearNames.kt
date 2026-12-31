package net.akazakov.unitcast.engine

import net.akazakov.unitcast.language.LanguageSet
import net.akazakov.unitcast.parser.core.catalog.CatalogUnit
import net.akazakov.unitcast.parser.core.catalog.UnitReading
import net.akazakov.unitcast.parser.core.language.UnitNames
import net.akazakov.unitcast.parser.core.language.UnitPlace
import net.akazakov.unitcast.parser.core.tree.UnitExpression
import net.akazakov.unitcast.units.key
import net.akazakov.unitcast.units.usual
import java.util.Optional
import java.util.concurrent.ConcurrentHashMap

/**
 * Names of units for texts that can be typed again: whatever a user means by a word, they get the same unit.
 * [meaningsOf] tells the units of a text, first the usual ones and then those with each reading of its words, or
 * `null` if it has no meaning.
 */
internal class ClearNames(
    private val language: LanguageSet,
    private val meaningsOf: (String) -> List<List<UnitExpression>>?,
) {
    private val spellings: Map<CatalogUnit, List<String>> by lazy {
        language.shownSpellings.filter { it.writtenAfter && !it.isUnlikely && !it.isPart }
            .mapNotNull { spelling -> unitOf(spelling.reading)?.let { it to spelling.text } }
            .groupBy({ it.first }, { it.second })
    }

    /** All that people can type for this [unit], if it is a single one. */
    fun spellingsOf(unit: UnitExpression): List<String> =
        unit.factors.singleOrNull()?.takeIf { it.exponent == 1 }?.let { spellings[it.unit] }.orEmpty()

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

    /** These do not depend on the user, so that they are found only once. */
    private val otherNames = ConcurrentHashMap<OtherName, Optional<String>>()

    /**
     * More names for a sentence, where even a name that means its unit alone can get another meaning: instead of each
     * name with several meanings, first the symbol or else another spelling that usually means the unit, and then one
     * that means nothing else to anybody. A unit without such a spelling has the name in [clear].
     */
    fun others(clear: UnitNames): List<UnitNames> = listOf(false, true).map { isOnly ->
        UnitNames { unit, place ->
            val name = OtherName(unit, language.units.nameOf(unit, place), isOnly)
            otherNames.getOrPut(name) { Optional.ofNullable(otherName(name)) }.orElseGet { clear.nameOf(unit, place) }
        }
    }

    private fun otherName(wanted: OtherName): String? {
        val (unit, name, isOnly) = wanted

        fun meanings(text: String) =
            meaningsOf("1 $text")?.map { units -> units.map { it.usual().key() } == listOf(unit.usual.id) }
        // In a language that nobody types here, a name has no meaning at all.
        if (meanings(name)?.all { it } != false) return name
        val symbol = language.units.symbolOf(unit, UnitPlace.After(null))
        return spellings[unit].orEmpty().filter { it != name }.sortedByDescending { it == symbol }.find { spelling ->
            meanings(spelling)?.let { all -> if (isOnly) all.all { it } else all.first() } == true
        }
    }

    /** What to write for the full [name] of the [unit]: a spelling that [isOnly] its own, or one that usually is. */
    private data class OtherName(val unit: CatalogUnit, val name: String, val isOnly: Boolean)

    private fun unitOf(reading: UnitReading): CatalogUnit? =
        reading.factors.singleOrNull()?.unit?.takeIf { reading == UnitReading(it) }
}
