package net.akazakov.unitcast.parser.core.token

import net.akazakov.unitcast.parser.core.ReadingChoice
import net.akazakov.unitcast.parser.core.catalog.Reading
import net.akazakov.unitcast.parser.core.catalog.UnitSpelling
import net.akazakov.unitcast.parser.core.language.NumberWord
import net.akazakov.unitcast.parser.core.language.WordRole
import net.akazakov.unitcast.parser.core.rule.WordMatch
import net.akazakov.unitcast.parser.core.tree.Constant
import net.akazakov.unitcast.parser.core.tree.NamedZone

/** Which words between two values can follow digits. */
internal enum class AfterDigits {
    /** Not those that give way to a unit of an earlier language. */
    UnitsFirst,
    EveryWord,
}

/** What the phrases of one query can stand for. */
internal class QueryWords(
    private val tokens: TokenList,
    private val lexicon: Lexicon,
    private val region: String,
    preferred: List<Reading>,
    choices: List<ReadingChoice>,
    after: AfterDigits,
) {
    private val preference = preferred.distinct().withIndex().associate { (rank, reading) -> reading to rank }

    val phrases: List<List<Phrase>> =
        List(tokens.size) { start ->
            ends(start).map { Phrase(it, lexicon.usesOf(tokens, start, it, after)) }.filter { it.uses.isNotEmpty() }
        }

    /** Whether a word after digits gives way to a unit. */
    val hasWordsBehindUnits: Boolean
        get() = phrases.withIndex().any { (start, ends) ->
            tokens.isAfterNumber(start) && ends.any { phrase ->
                phrase.uses.any { !it.followsDigits }
            }
        }

    val functions: FunctionWords = FunctionWords(tokens, lexicon)
    private val places = PlaceWords(tokens, lexicon, preference, choices)

    /** What can be written with the tokens from the start up to [end]. */
    class Phrase(val end: Int, val uses: List<WordUse>)

    /** The ends of all phrases that could start at [start], the longest first. */
    fun ends(start: Int): IntProgression = minOf(start + MAX_PHRASE_TOKENS, tokens.size) downTo start + 1

    /**
     * Units whose name has these tokens. If [isNumbered], the name has to begin with a number: only a slash or a word
     * like it makes a number a part of a name.
     */
    fun unitsAt(start: Int, end: Int, isNumbered: Boolean = false): List<UnitSpelling> {
        val isNumber = tokens[start] is Token.Number
        if (isNumber != isNumbered) return emptyList()
        return lexicon.unitsOf(tokens.key(start, end), region, preference)
    }

    /** The longest phrase at [start] with a use of the type [T] that [select] maps to a value. */
    inline fun <reified T : WordUse, R> find(start: Int, select: (T) -> R?): WordMatch<R>? {
        for (phrase in phrases.getOrElse(start) { emptyList() }) {
            val value = phrase.uses.firstNotNullOfOrNull { use -> (use as? T)?.let(select) }
            if (value != null) return WordMatch(phrase.end, value)
        }
        return null
    }

    /** The longest phrase at [start] with a [role], and the number that belongs to it. */
    fun roleAt(start: Int, role: WordRole): WordMatch<Int?>? =
        find<WordUse.Role, WordUse.Role>(start) { use -> use.takeIf { it.role == role } }
            ?.let { WordMatch(it.end, it.value.value) }

    /** Whether some phrase of the query has the [role]. */
    fun hasRole(role: WordRole): Boolean =
        phrases.any { ends -> ends.any { phrase -> phrase.uses.any { it is WordUse.Role && it.role == role } } }

    fun constantAt(start: Int): WordMatch<Constant>? = find<WordUse.Mathematical, Constant>(start) { it.constant }

    /** The longest name of a zone or a place at [start]. */
    fun zoneAt(start: Int): WordMatch<NamedZone>? =
        ends(start).firstNotNullOfOrNull { end -> places.zoneOf(start, end)?.let { WordMatch(end, it) } }

    fun numberWordAt(start: Int): WordMatch<NumberWord>? = find<WordUse.Number, NumberWord>(start) { it.word }

    fun monthAt(start: Int): WordMatch<Int>? = find<WordUse.Month, Int>(start) { it.number }

    fun weekdayAt(start: Int): WordMatch<Int>? = find<WordUse.Weekday, Int>(start) { it.number }

    /** Whether the catalog or the language pack knows this phrase. Some units have a meaning only before a number. */
    fun isKnown(start: Int, end: Int): Boolean = phrases[start].any { it.end == end } ||
        unitsAt(start, end).any { it.writtenAfter || tokens[end] is Token.Number || numberWordAt(end) != null }
}

private fun TokenList.isAfterNumber(index: Int): Boolean = index > 0 && this[index - 1] is Token.Number

/** What the tokens can stand for. One capital letter is rather a unit than a word, unless it begins the query. */
private fun Lexicon.usesOf(tokens: TokenList, start: Int, end: Int, after: AfterDigits): List<WordUse> {
    val key = tokens.key(start, end)
    val isSymbol = start > 0 && key.length == 1 && key.first().isUpperCase()
    val isUnit = tokens.isAfterNumber(start) && (!tokens[start].spaceBefore || after == AfterDigits.UnitsFirst)
    return usesOf(key).filterNot { use ->
        (isUnit && !use.followsDigits) || (isSymbol && use is WordUse.Role && use.exactKey == null)
    }
}
