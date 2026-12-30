package net.akazakov.unitcast.parser.core.token

import net.akazakov.unitcast.parser.core.catalog.Reading
import net.akazakov.unitcast.parser.core.catalog.UnitCatalog
import net.akazakov.unitcast.parser.core.catalog.UnitSpelling
import net.akazakov.unitcast.parser.core.language.FunctionName
import net.akazakov.unitcast.parser.core.language.LanguagePack
import net.akazakov.unitcast.parser.core.tree.NamedZone

/** The longest phrase of the catalog or of the language pack has this many tokens. */
internal const val MAX_PHRASE_TOKENS = 7

/** Everything that is known about words, whatever the query is. */
internal class Lexicon(private val catalog: UnitCatalog, private val language: LanguagePack) {
    private val uses: Map<String, List<KnownPhrase>> = wordUses(language)
    private val phraseBeginnings: Set<String> =
        (catalog.phrases + uses.keys).flatMapTo(HashSet(), ::beginnings)
    private val abbreviations: Set<String> = (catalog.phrases + uses.keys).filterTo(HashSet()) { it.endsWith(DOT) }

    /** Every single word of a phrase. Most queries need none of them. */
    private val words: Set<String> by lazy {
        (catalog.phrases + uses.keys).map { phrase -> phrase.split(' ', '-', '\'') }.filter { it.size > 1 }
            .flatMapTo(HashSet()) { it }
    }

    /** What [key] can stand for. A phrase with matching accents comes before one with others. */
    fun usesOf(key: String): List<WordUse> {
        val known = uses[foldedKey(key)] ?: return emptyList()
        val lower = key.lowercase()
        return known.sortedBy { it.key != lower }.map { it.use }
            .filter { it !is WordUse.Role || it.exactKey == null || it.exactKey == key }
    }

    /** Whether the language pack has this [key]. */
    fun isPhrase(key: String): Boolean = foldedKey(key) in uses

    /** Whether [key] is a word for a number. */
    fun isNumber(key: String): Boolean = uses[foldedKey(key)].orEmpty().any { it.use is WordUse.Number }

    /** Whether [key] is a phrase, a word of one, or a place. Some units are only valid if [isBeforeNumber]. */
    fun isWord(key: String, isBeforeNumber: Boolean): Boolean {
        val folded = foldedKey(key)
        val isUnit = folded in catalog.phrases && (isBeforeNumber || catalog.isAfterNumber(folded))
        return isUnit || isPhrase(key) || folded in words || (key.length > 1 && zonesOf(key).isNotEmpty())
    }

    /** The smallest number in [preference] comes first. */
    fun unitsOf(key: String, region: String, preference: Map<Reading, Int>): List<UnitSpelling> =
        catalog.find(key, region, preference)

    /** The places that [key] can mean, the best one first. */
    fun zonesOf(key: String): List<NamedZone> = language.zones.meaningsOf(key)

    fun functionOf(key: String): FunctionName? = usesOf(key).firstNotNullOfOrNull { it as? WordUse.Function }?.name

    /** Whether [key] is a phrase if a dot follows it. */
    fun isAbbreviation(key: String): Boolean = foldedKey(key) + DOT in abbreviations

    /** Whether more words have to follow for [key] to be a phrase. */
    fun isBeginning(key: String): Boolean = foldedKey(key) in phraseBeginnings || language.zones.isBeginning(key)

    private fun beginnings(phrase: String): List<String> =
        phrase.indices.filter { phrase[it] == ' ' }.map { phrase.substring(0, it) }

    private companion object {
        const val DOT = "."
    }
}
