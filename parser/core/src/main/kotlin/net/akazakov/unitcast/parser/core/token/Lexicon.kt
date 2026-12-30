package net.akazakov.unitcast.parser.core.token

import net.akazakov.unitcast.parser.core.catalog.UnitCatalog
import net.akazakov.unitcast.parser.core.catalog.UnitReading
import net.akazakov.unitcast.parser.core.catalog.UnitSpelling
import net.akazakov.unitcast.parser.core.language.LanguagePack
import net.akazakov.unitcast.parser.core.tree.MathFunction
import net.akazakov.unitcast.parser.core.tree.NamedZone

/** The longest phrase of the catalog or of the language pack has this many tokens. */
internal const val MAX_PHRASE_TOKENS = 7

/** Everything that is known about words, whatever the query is. */
internal class Lexicon(private val catalog: UnitCatalog, private val language: LanguagePack) {
    private val uses: Map<String, List<WordUse>> = wordUses(language)
    private val phraseBeginnings: Set<String> =
        (catalog.phrases + uses.keys).flatMapTo(HashSet(), ::beginnings)
    private val abbreviations: Set<String> = (catalog.phrases + uses.keys).filterTo(HashSet()) { it.endsWith(DOT) }

    fun usesOf(key: String): List<WordUse> =
        uses[key.lowercase()].orEmpty().filter { it !is WordUse.Role || it.exactKey == null || it.exactKey == key }

    /** The smallest number in [preference] comes first. */
    fun unitsOf(key: String, region: String, preference: Map<UnitReading, Int>): List<UnitSpelling> =
        catalog.find(key, region, preference)

    fun zoneOf(key: String): NamedZone? = language.zones.find(key)

    fun isFunctionName(key: String): Boolean = functionOf(key) != null

    fun functionOf(key: String): MathFunction? = usesOf(key).firstNotNullOfOrNull { it as? WordUse.Function }?.function

    /** Whether [key] is a phrase if a dot follows it. */
    fun isAbbreviation(key: String): Boolean = key.lowercase() + DOT in abbreviations

    /** Whether more words have to follow for [key] to be a phrase. */
    fun isBeginning(key: String): Boolean = key.lowercase() in phraseBeginnings || language.zones.isBeginning(key)

    private fun beginnings(phrase: String): List<String> =
        phrase.indices.filter { phrase[it] == ' ' }.map { phrase.substring(0, it) }

    private companion object {
        const val DOT = "."
    }
}
