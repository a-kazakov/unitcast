package net.akazakov.unitcast.parser.core.token

import net.akazakov.unitcast.parser.core.ReadingChoice
import net.akazakov.unitcast.parser.core.language.NumberSuffix
import net.akazakov.unitcast.parser.core.language.NumberWord
import net.akazakov.unitcast.parser.core.language.WordRole
import net.akazakov.unitcast.parser.core.rule.WordMatch
import net.akazakov.unitcast.parser.core.tree.Constant
import net.akazakov.unitcast.parser.core.tree.NamedZone

/**
 * What the phrases of one query can stand for.
 *
 * If there is an [earlier] object for the same query with other choices, this one takes over all phrases but those of
 * the [changes] between them.
 */
internal class QueryWords(
    private val tokens: TokenList,
    lexicon: Lexicon,
    priorities: Priorities,
    val choices: List<ReadingChoice>,
    precedence: Precedence,
    languages: WordLanguages = WordLanguages(tokens, lexicon, priorities),
    private val earlier: QueryWords? = null,
    private val changes: List<Change> = emptyList(),
) {
    val reach: Reach = Reach()
    private val knownEnds: Memo<Int> = Memo(reach, earlier?.knownEnds, changes)
    private val suffixes: Memo<NumberSuffix?> = Memo(reach, earlier?.suffixes, changes)
    private val zones: Memo<WordMatch<NamedZone>?> = Memo(reach, earlier?.zones, changes)

    val meanings: PhraseMeanings = PhraseMeanings(tokens, lexicon, choices, precedence, languages, reach)

    private val phrases: List<Phrases> =
        List(tokens.size) { start ->
            earlier?.takeIf { changes.none { it.start == start } }?.phrases?.get(start) ?: Phrases(
                tokens.ends(start).map { Phrase(it, meanings.usesAt(start, it)) }.filter { it.ranked.isNotEmpty() },
            )
        }

    /** Whether a word after digits gives way to a unit. */
    val hasWordsBehindUnits: Boolean
        get() = phrases.withIndex().any { (start, phrases) ->
            tokens.isAfterNumber(start) && phrases.all.any { phrase -> phrase.ranked.any { it.givesWay } }
        }

    val functions: FunctionWords = FunctionWords(tokens) { start, end ->
        phrasesAt(start).find { it.end == end }?.uses.orEmpty()
    }
    private val places = PlaceWords(tokens, priorities, choices, languages)

    /** What can be written with the tokens from the start up to [end]. */
    class Phrase(val end: Int, val ranked: List<RankedUse>) {
        val uses: List<WordUse> = ranked.map { it.use }
    }

    /** The phrases that begin with one token, the longest first. */
    private class Phrases(val all: List<Phrase>) {
        /** The identifiers of their roles. */
        val roles: Set<String> = all.flatMap { it.uses }.mapNotNullTo(HashSet()) { (it as? WordUse.Role)?.role?.id }
    }

    /** The phrases that begin at [start], the longest first. */
    fun phrasesAt(start: Int): List<Phrase> {
        reach.add(start)
        return if (start in phrases.indices) phrases[start].all else emptyList()
    }

    /** The longest phrase at [start] with a use of the type [T] that [select] maps to a value. */
    inline fun <reified T : WordUse, R> find(start: Int, select: (T) -> R?): WordMatch<R>? {
        for (phrase in phrasesAt(start)) {
            val value = phrase.uses.firstNotNullOfOrNull { use -> (use as? T)?.let(select) }
            if (value != null) return WordMatch(phrase.end, value)
        }
        return null
    }

    /** The longest phrase at [start] with a [role], and the number that belongs to it. */
    fun roleAt(start: Int, role: WordRole): WordMatch<Int?>? = if (hasRoleAt(start, role)) {
        find<WordUse.Role, WordUse.Role>(start) { use -> use.takeIf { it.role == role } }
            ?.let { WordMatch(it.end, it.value.value) }
    } else {
        null
    }

    private fun hasRoleAt(start: Int, role: WordRole): Boolean {
        reach.add(start)
        return start in phrases.indices && role.id in phrases[start].roles
    }

    /** Whether some phrase of the query has the [role], or had it before the changes. */
    fun hasRole(role: WordRole): Boolean = role.id in roles

    private val roles: Set<String> by lazy(LazyThreadSafetyMode.NONE) {
        val new = if (earlier == null) phrases else changes.map { phrases[it.start] }
        new.filter { it.roles.isNotEmpty() }.flatMapTo(HashSet(earlier?.roles.orEmpty())) { it.roles }
    }

    /** The longest name of a zone or a place at [start]. */
    fun zoneAt(start: Int): WordMatch<NamedZone>? = zones.getOrPut(start) {
        reach.add(start)
        tokens.ends(start).firstNotNullOfOrNull { end -> places.zoneOf(start, end)?.let { WordMatch(end, it) } }
    }

    fun numberWordAt(start: Int): WordMatch<NumberWord>? = find<WordUse.Number, NumberWord>(start) { it.word }

    /** Whether the word for a number at [start] rather means something else, because there are digits before it. */
    fun isUnlikelyNumber(start: Int): Boolean = tokens.isAfterNumber(start) &&
        phrasesAt(start).firstNotNullOfOrNull { phrase -> phrase.ranked.find { it.use is WordUse.Number } }
            ?.isBehindUnit == true

    /** The letters at [start] that multiply the number before them. */
    fun suffixAt(start: Int): NumberSuffix? = suffixes.getOrPut(start) { meanings.suffixAt(start) }

    /** The end of the longest phrase at [start] that the catalog or the language pack knows, or [start]. */
    fun knownEndAt(start: Int): Int = knownEnds.getOrPut(start) {
        tokens.ends(start).firstOrNull { isKnown(start, it) } ?: start
    }

    /** Whether the catalog or the language pack knows this phrase. Some units have a meaning only before a number. */
    fun isKnown(start: Int, end: Int): Boolean = phrasesAt(start).any { it.end == end } ||
        meanings.unitsAt(start, end).any { it.writtenAfter || tokens[end] is Token.Number || numberWordAt(end) != null }
}

/** Whether a phrase that begins at [start] or later goes on behind the token before [end]. */
internal fun QueryWords.isInsidePhrase(start: Int, end: Int): Boolean =
    (start..<end).any { index -> phrasesAt(index).any { it.end > end } }

/** Whether a word for a number ends before the token [end]. */
internal fun QueryWords.isNumberWordBefore(end: Int): Boolean =
    meanings.startsBefore(end).any { start -> numberWordAt(start)?.end == end }

internal fun QueryWords.constantAt(start: Int): WordMatch<Constant>? =
    find<WordUse.Mathematical, Constant>(start) { it.constant }

internal fun QueryWords.monthAt(start: Int): WordMatch<Int>? = find<WordUse.Month, Int>(start) { it.number }

internal fun QueryWords.weekdayAt(start: Int): WordMatch<Int>? = find<WordUse.Weekday, Int>(start) { it.number }

/** The ends of all phrases that could start at [start], the longest first. */
internal fun TokenList.ends(start: Int): IntProgression = minOf(start + MAX_PHRASE_TOKENS, size) downTo start + 1

internal fun TokenList.isAfterNumber(index: Int): Boolean = index > 0 && this[index - 1] is Token.Number
