package net.akazakov.unitcast.parser.core.token

import net.akazakov.unitcast.parser.core.ReadingChoice
import net.akazakov.unitcast.parser.core.catalog.Reading
import net.akazakov.unitcast.parser.core.catalog.UnitSpelling
import net.akazakov.unitcast.parser.core.language.NumberWord
import net.akazakov.unitcast.parser.core.language.WordRole
import net.akazakov.unitcast.parser.core.rule.WordMatch
import net.akazakov.unitcast.parser.core.tree.Constant
import net.akazakov.unitcast.parser.core.tree.NamedZone

/** What the phrases of one query can stand for. */
internal class QueryWords(
    private val tokens: TokenList,
    private val lexicon: Lexicon,
    private val region: String,
    preferred: List<Reading>,
    choices: List<ReadingChoice>,
) {
    private val preference = preferred.distinct().withIndex().associate { (rank, reading) -> reading to rank }

    val phrases: List<List<Phrase>> =
        List(tokens.size) { start ->
            ends(start).map { Phrase(it, lexicon.usesOf(tokens.key(start, it))) }.filter { it.uses.isNotEmpty() }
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

    fun constantAt(start: Int): WordMatch<Constant>? = find<WordUse.Mathematical, Constant>(start) { it.constant }

    /** The longest name of a zone or a place at [start]. */
    fun zoneAt(start: Int): WordMatch<NamedZone>? =
        ends(start).firstNotNullOfOrNull { end -> places.zoneOf(start, end)?.let { WordMatch(end, it) } }

    fun numberWordAt(index: Int): NumberWord? = singleWordAt<WordUse.Number>(index)?.word

    fun monthAt(index: Int): Int? = singleWordAt<WordUse.Month>(index)?.number

    fun weekdayAt(index: Int): Int? = singleWordAt<WordUse.Weekday>(index)?.number

    private inline fun <reified T : WordUse> singleWordAt(index: Int): T? =
        find<T, T>(index) { it }?.takeIf { it.end == index + 1 }?.value

    /** Whether the catalog or the language pack knows this phrase. Some units have a meaning only before a number. */
    fun isKnown(start: Int, end: Int): Boolean = phrases[start].any { it.end == end } ||
        unitsAt(start, end).any { it.writtenAfter || tokens[end] is Token.Number }
}
