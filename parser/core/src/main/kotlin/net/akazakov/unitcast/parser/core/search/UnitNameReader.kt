package net.akazakov.unitcast.parser.core.search

import net.akazakov.unitcast.parser.core.ReadingChoice
import net.akazakov.unitcast.parser.core.Span
import net.akazakov.unitcast.parser.core.catalog.UnitSpelling
import net.akazakov.unitcast.parser.core.rule.WrittenUnit
import net.akazakov.unitcast.parser.core.token.NumberSuffixes
import net.akazakov.unitcast.parser.core.token.QueryWords
import net.akazakov.unitcast.parser.core.token.Token
import net.akazakov.unitcast.parser.core.token.TokenList
import net.akazakov.unitcast.parser.core.token.WordUse
import net.akazakov.unitcast.parser.core.tree.UnitExpression
import net.akazakov.unitcast.parser.core.tree.UnitFactor

/** A word or a phrase for a unit, up to the token [end]. */
internal class UnitName(val end: Int, val spelling: UnitSpelling, val evidence: Evidence, private val span: Span) {
    fun toUnit(exponent: Int): WrittenUnit {
        val factors = spelling.reading.factors.map { UnitFactor(it.unit, it.exponent * exponent, span) }
        return WrittenUnit(UnitExpression(factors), spelling.reading.count, spelling.isPart)
    }
}

/** Reads the names of units and gives a cost to each of their readings. */
internal class UnitNameReader(
    private val tokens: TokenList,
    private val words: QueryWords,
    private val suffixes: NumberSuffixes,
    private val readings: ReadingIndex,
    choices: List<ReadingChoice>,
) {
    private val names = HashMap<Pair<Int, Boolean>, List<UnitName>>()

    /** The choices that name a reading which exists at their place. */
    private val choices: List<ReadingChoice> =
        choices.filter { choice ->
            (0..<tokens.size).any { start ->
                tokens[start].span.start == choice.span.start && readingsAt(start, choice.span).contains(choice.reading)
            }
        }

    /**
     * All readings of all names at [start]. The first reading of the longest name costs nothing.
     *
     * If [isBeforeNumber], only the names that may stand before a number. Otherwise a sign that may stand on both sides
     * belongs to the number after it.
     */
    fun namesAt(start: Int, isBeforeNumber: Boolean = false): List<UnitName> = names.getOrPut(start to isBeforeNumber) {
        var isShorter = false
        words.ends(start).flatMap { end ->
            val spellings = words.unitsAt(start, end).takeUnless { isFunction(start, end) }.orEmpty()
            val before = spellings.filter { it.writtenBefore }
            val usable = when {
                isBeforeNumber -> before

                tokens[end] !is Token.Number -> spellings.filter { it.writtenAfter }

                isAfterNumber(start) -> spellings.filter { it.writtenAfter && !it.writtenBefore }

                // The number is the amount of this unit, and not its exponent.
                else -> spellings.filter { unit -> unit.writtenAfter && before.none { it.reading == unit.reading } }
            }
            namesOf(start, end, usable, isShorter)
                .also { isShorter = isShorter || (usable.isNotEmpty() && !endsWithRole(start, end)) }
        }
    }

    private fun isAfterNumber(start: Int): Boolean =
        start > 0 && (tokens[start - 1] is Token.Number || suffixes.suffixAt(start - 1) != null)

    /** The longest name at [start] that begins with a number, such as the length of a unit in a smaller one. */
    fun numberedNamesAt(start: Int): List<UnitName> = words.ends(start)
        .map { end -> namesOf(start, end, words.unitsAt(start, end, isNumbered = true), isShorter = false) }
        .firstOrNull { it.isNotEmpty() }
        .orEmpty()

    private fun namesOf(start: Int, end: Int, spellings: List<UnitSpelling>, isShorter: Boolean): List<UnitName> {
        val span = tokens.span(start, end)
        val choice = choices.firstOrNull { it.span.overlaps(span) }
        val isLater = isShorter || isOtherwiseUsed(start, end) || endsWithRole(start, end)
        return spellings.distinctBy { it.reading }.withIndex()
            .filter { (_, spelling) -> choice == null || (choice.span == span && choice.reading == spelling.reading) }
            .map { (rank, spelling) ->
                val cost = if (choice == null) costOf(rank, isLater) else 0
                UnitName(end, spelling, Evidence.of(readings.numberOf(span, rank, spelling.reading), cost), span)
            }
    }

    /** One demotion costs more than any sum of ranks that can decide between equal numbers of demotions. */
    private fun costOf(rank: Int, isShorter: Boolean): Int = when {
        isShorter -> DEMOTION + SHORTER + rank
        rank > 0 -> DEMOTION + rank
        else -> 0
    }

    /** Whether the first word multiplies the number before it, or a longer phrase begins with a word of a rule. */
    private fun isOtherwiseUsed(start: Int, end: Int): Boolean = suffixes.suffixAloneAt(start) != null ||
        words.phrases[start].any { phrase ->
            phrase.end < end && tokens[phrase.end].spaceBefore && phrase.uses.any { it is WordUse.Role }
        }

    /** Whether the last word of a phrase is one of a rule and the text goes on, as `in` before a target. */
    private fun endsWithRole(start: Int, end: Int): Boolean {
        val last = end - 1
        return end < tokens.size && last > start && tokens[last].spaceBefore &&
            words.phrases[last].any { phrase -> phrase.end == end && phrase.uses.any { it is WordUse.Role } }
    }

    private fun isFunction(start: Int, end: Int): Boolean =
        tokens.isSymbol(end, "(") && words.functions.callAt(start)?.end == end

    private fun readingsAt(start: Int, span: Span) =
        words.ends(start).filter { tokens.span(start, it) == span }.flatMap { words.unitsAt(start, it) }.map {
            it.reading
        }

    private fun Span.overlaps(other: Span): Boolean = start < other.end && other.start < end

    private companion object {
        const val DEMOTION = 100
        const val SHORTER = 50
    }
}
