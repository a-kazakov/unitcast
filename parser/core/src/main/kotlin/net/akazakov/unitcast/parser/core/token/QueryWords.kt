package net.akazakov.unitcast.parser.core.token

import net.akazakov.unitcast.parser.core.ReadingChoice
import net.akazakov.unitcast.parser.core.language.NumberWord
import net.akazakov.unitcast.parser.core.language.WordRole
import net.akazakov.unitcast.parser.core.rule.WordMatch
import net.akazakov.unitcast.parser.core.tree.Constant
import net.akazakov.unitcast.parser.core.tree.NamedZone

/** What the phrases of one query can stand for. */
internal class QueryWords(
    private val tokens: TokenList,
    lexicon: Lexicon,
    region: String,
    priorities: Priorities,
    choices: List<ReadingChoice>,
    precedence: Precedence,
    languages: WordLanguages = WordLanguages(tokens, lexicon, region, priorities),
) {
    val meanings: PhraseMeanings = PhraseMeanings(tokens, lexicon, region, priorities, choices, precedence, languages)

    val phrases: List<List<Phrase>> =
        List(tokens.size) { start ->
            tokens.ends(start).map { Phrase(it, meanings.usesAt(start, it)) }.filter { it.ranked.isNotEmpty() }
        }

    /** Whether a word after digits gives way to a unit. */
    val hasWordsBehindUnits: Boolean
        get() = phrases.withIndex().any { (start, ends) ->
            tokens.isAfterNumber(start) && ends.any { phrase -> phrase.ranked.any { it.givesWay } }
        }

    val functions: FunctionWords = FunctionWords(tokens) { start, end ->
        phrases[start].find { it.end == end }?.uses.orEmpty()
    }
    private val places = PlaceWords(tokens, lexicon, priorities.ranks, choices, languages)

    /** What can be written with the tokens from the start up to [end]. */
    class Phrase(val end: Int, val ranked: List<RankedUse>) {
        val uses: List<WordUse> = ranked.map { it.use }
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
        tokens.ends(start).firstNotNullOfOrNull { end -> places.zoneOf(start, end)?.let { WordMatch(end, it) } }

    fun numberWordAt(start: Int): WordMatch<NumberWord>? = find<WordUse.Number, NumberWord>(start) { it.word }

    /** Whether the word for a number at [start] rather means something else, because there are digits before it. */
    fun isUnlikelyNumber(start: Int): Boolean = tokens.isAfterNumber(start) &&
        phrases[start].firstNotNullOfOrNull { phrase -> phrase.ranked.find { it.use is WordUse.Number } }
            ?.isBehindUnit == true

    fun monthAt(start: Int): WordMatch<Int>? = find<WordUse.Month, Int>(start) { it.number }

    fun weekdayAt(start: Int): WordMatch<Int>? = find<WordUse.Weekday, Int>(start) { it.number }

    /** Whether the catalog or the language pack knows this phrase. Some units have a meaning only before a number. */
    fun isKnown(start: Int, end: Int): Boolean = phrases[start].any { it.end == end } ||
        meanings.unitsAt(start, end).any { it.writtenAfter || tokens[end] is Token.Number || numberWordAt(end) != null }
}

/** The ends of all phrases that could start at [start], the longest first. */
internal fun TokenList.ends(start: Int): IntProgression = minOf(start + MAX_PHRASE_TOKENS, size) downTo start + 1

internal fun TokenList.isAfterNumber(index: Int): Boolean = index > 0 && this[index - 1] is Token.Number
