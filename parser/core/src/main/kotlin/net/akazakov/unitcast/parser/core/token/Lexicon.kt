package net.akazakov.unitcast.parser.core.token

import net.akazakov.unitcast.parser.core.catalog.Reading
import net.akazakov.unitcast.parser.core.catalog.Scored
import net.akazakov.unitcast.parser.core.catalog.UnitCatalog
import net.akazakov.unitcast.parser.core.catalog.UnitSpelling
import net.akazakov.unitcast.parser.core.language.FunctionName
import net.akazakov.unitcast.parser.core.language.LanguagePack
import net.akazakov.unitcast.parser.core.language.NumberSuffix
import net.akazakov.unitcast.parser.core.tree.NamedZone

/** The longest phrase of the catalog or of the language pack has this many tokens. */
internal const val MAX_PHRASE_TOKENS = 9

/** Everything that is known about words, whatever the query is. */
internal class Lexicon(
    private val catalog: UnitCatalog,
    private val pack: LanguagePack,
    /** The words between two values. */
    val relations: Relations,
) {
    private val codes = pack.languages.map { it.code }
    private val uses: Map<String, List<KnownPhrase>> = wordUses(pack)

    /** Letters that multiply the number before them, by themselves in lower case. */
    private val suffixes: Map<String, List<Pair<String, NumberSuffix>>> =
        pack.languages.flatMap { language -> language.numberSuffixes.map { language.code to it } }
            .groupBy { (_, suffix) -> suffix.text.lowercase() }
    private val phraseBeginnings: Set<String> =
        (catalog.phrases + uses.keys).flatMapTo(HashSet(), ::beginnings)
    private val abbreviations: Set<String> = (catalog.phrases + uses.keys).filterTo(HashSet()) { it.endsWith(DOT) }

    /** Every single word of a phrase. Most queries need none of them. */
    private val words: Set<String> by lazy {
        (catalog.phrases + uses.keys).map { phrase -> phrase.split(' ', '-', '\'') }.filter { it.size > 1 }
            .flatMapTo(HashSet()) { it }
    }

    /** What [key] can stand for. A phrase with matching accents comes before one with others. */
    fun usesOf(key: String): List<KnownPhrase> {
        val known = uses[foldedKey(key)] ?: return emptyList()
        val lower = key.lowercase()
        return known.sortedBy { it.key != lower }
            .filter { it.use !is WordUse.Role || it.use.exactKey == null || it.use.exactKey == key }
    }

    /** What the phrase [key] can stand for in each language that knows it. */
    fun meaningsOf(key: String, priorities: Priorities, isAfterNumber: Boolean): List<Meaning> {
        val folded = foldedKey(key)
        val letters = if (isAfterNumber) suffixes[key.lowercase()].orEmpty() else emptyList()
        val inUnits = catalog.languagesOf(folded)
        if (folded !in uses && letters.isEmpty() && inUnits.isEmpty()) return emptyList()
        val words = usesOf(key).groupBy({ it.language }, { it.use })
        val known = inUnits + words.keys + letters.map { it.first }
        return codes.filter { it in known }.mapNotNull { language ->
            val units = catalog.find(key, priorities, mapOf(language to 1.0))
            val suffix = letters.find { it.first == language }?.second
            // A language may know it only in another letter case.
            Meaning(language, folded, words[language].orEmpty(), suffix, units).takeUnless { it.isNothing }
        }
    }

    /** The languages in which [key] is the name of a place that others do not know. */
    fun languagesOfPlace(key: String): Set<String> = if (key.length > 1) pack.zones.languagesOf(key) else emptySet()

    /** Whether the language pack has this [key]. */
    fun isPhrase(key: String): Boolean = foldedKey(key) in uses

    /** Whether the language pack uses [key] for this. */
    fun isUsed(key: String, isUse: (WordUse) -> Boolean): Boolean = uses[foldedKey(key)].orEmpty().any { isUse(it.use) }

    /**
     * Whether [key] is a phrase, a word of one unless it [isAlone], or a place. Some units are only valid if
     * [isBeforeNumber].
     */
    fun isWord(key: String, isBeforeNumber: Boolean, isAlone: Boolean = false): Boolean {
        val folded = foldedKey(key)
        val isUnit = folded in catalog.phrases && (isBeforeNumber || catalog.isAfterNumber(folded))
        return isUnit || isPhrase(key) || (!isAlone && folded in words) ||
            (key.length > 1 && zonesOf(key).isNotEmpty())
    }

    /** The units of the languages with [weights], the best one first. */
    fun unitsOf(key: String, priorities: Priorities, weights: Map<String, Double>): List<Scored<UnitSpelling>> =
        catalog.find(key, priorities, weights)

    /** The places that [key] can mean, the best one first. Its names in the first of the [languages] come first. */
    fun zonesOf(key: String, languages: Collection<String> = codes): List<NamedZone> =
        pack.zones.meaningsOf(key, languages.toList())

    fun functionOf(key: String): FunctionName? = usesOf(key).firstNotNullOfOrNull { it.use as? WordUse.Function }?.name

    /** Whether [key] is a phrase if a dot follows it. */
    fun isAbbreviation(key: String): Boolean = foldedKey(key) + DOT in abbreviations

    /** Whether more words have to follow for [key] to be a phrase. */
    fun isBeginning(key: String): Boolean = foldedKey(key) in phraseBeginnings || pack.zones.isBeginning(key)

    private companion object {
        const val DOT = "."
    }
}

/** Whether [key] is a word for an operator. */
internal fun Lexicon.isOperator(key: String): Boolean = isUsed(key) { it is WordUse.Operator }

private fun beginnings(phrase: String): List<String> =
    phrase.indices.filter { phrase[it] == ' ' }.map { phrase.substring(0, it) }
