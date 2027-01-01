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
import net.akazakov.unitcast.parser.core.token.constantAt
import net.akazakov.unitcast.parser.core.token.ends
import net.akazakov.unitcast.parser.core.token.isNumberWordBefore
import net.akazakov.unitcast.parser.core.tree.UnitExpression
import net.akazakov.unitcast.parser.core.tree.UnitFactor

/** A word or a phrase for a unit, up to the token [end]. */
internal class UnitName(
    val end: Int,
    val spelling: UnitSpelling,
    val evidence: Evidence,
    private val span: Span,
    /** Whether it has several words. */
    private val isPhrase: Boolean,
) {
    /**
     * The unit with the exponents before and after it. In a phrase for a quotient, such as `blip/zork`, each of them
     * belongs to the word next to it.
     */
    fun toUnit(before: Int = 1, after: Int = 1): WrittenUnit {
        val isQuotient = isPhrase && spelling.reading.factors.map { it.exponent > 0 }.toSet().size > 1
        val factors = spelling.reading.factors.map {
            val exponent = when {
                !isQuotient -> before * after
                it.exponent > 0 -> before
                else -> after
            }
            UnitFactor(it.unit, it.exponent * exponent, span)
        }
        return WrittenUnit(UnitExpression(factors), spelling.reading.count, spelling.isPart, spelling.singular)
    }
}

/** Reads the names of units and gives a cost to each of their readings. */
internal class UnitNameReader(
    private val tokens: TokenList,
    private val words: QueryWords,
    private val suffixes: NumberSuffixes,
    private val readings: ReadingIndex,
    private val findings: Findings,
    choices: List<ReadingChoice>,
) {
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
    fun namesAt(start: Int, isBeforeNumber: Boolean = false): List<UnitName> =
        (if (isBeforeNumber) findings.namesBeforeNumbers else findings.names).getOrPut(start) {
            namesNow(start, isBeforeNumber)
        }

    private fun namesNow(start: Int, isBeforeNumber: Boolean): List<UnitName> {
        var isShorter = false
        return tokens.ends(start).flatMap { end ->
            val spellings = words.meanings.unitsAt(start, end).takeUnless { isFunction(start, end) }.orEmpty()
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

    private fun isAfterNumber(start: Int): Boolean = start > 0 && (
        tokens[start - 1] is Token.Number ||
            suffixes.suffixAt(start - 1) != null ||
            words.isNumberWordBefore(start)
        )

    /** The longest name at [start] that begins with a number, such as the length of a unit in a smaller one. */
    fun numberedNamesAt(start: Int): List<UnitName> = tokens.ends(start)
        .map { end -> namesOf(start, end, words.meanings.unitsAt(start, end, isNumbered = true), isShorter = false) }
        .firstOrNull { it.isNotEmpty() }
        .orEmpty()

    private fun namesOf(start: Int, end: Int, spellings: List<UnitSpelling>, isShorter: Boolean): List<UnitName> {
        if (spellings.isEmpty()) return emptyList()
        words.reach.add(start)
        val span = tokens.span(start, end)
        val choice = choices.firstOrNull { it.span.overlaps(span) }
        val isLater = isShorter || isOtherwiseUsed(start, end) || endsWithRole(start, end) ||
            // It means the number unless this makes no sense.
            words.constantAt(start)?.end == end
        val isAmount = isNumberOfUnit(start, end)
        return spellings.distinctBy { it.reading }.withIndex()
            .filter { (_, spelling) -> choice == null || (choice.span == span && choice.reading == spelling.reading) }
            .map { (rank, spelling) ->
                val distance = words.meanings.distanceOf(start, end, spelling.reading)
                val later = if (isLater) LATER else 0
                val cost = if (choice != null) 0 else later + rank + Evidence.costOf(distance)
                val isWord = choice == null && (isAmount || words.meanings.isWord(start, end))
                val evidence = Evidence.of(readings.numberOf(span, rank, spelling.reading), cost) +
                    if (isWord) Evidence.lastResort() else Evidence.None
                UnitName(end, spelling, evidence, span, isPhrase = end - start > 1)
            }
    }

    /** Whether the first word multiplies the number before it, or a longer phrase begins with a word of a rule. */
    private fun isOtherwiseUsed(start: Int, end: Int): Boolean = suffixes.suffixAloneAt(start) != null ||
        words.phrasesAt(start).any { phrase ->
            phrase.end < end && tokens[phrase.end].spaceBefore && phrase.uses.any { it is WordUse.Role }
        }

    /** Whether the last word of a phrase is one of a rule and the text goes on, as `in` before a target. */
    private fun endsWithRole(start: Int, end: Int): Boolean {
        val last = end - 1
        return end < tokens.size && last > start && tokens[last].spaceBefore &&
            words.phrasesAt(last).any { phrase -> phrase.end == end && phrase.uses.any { it is WordUse.Role } }
    }

    private fun isFunction(start: Int, end: Int): Boolean =
        tokens.isSymbol(end, "(") && words.functions.callAt(start)?.end == end

    /** Whether the name is also a number, or an article after a word, that a unit follows, with no number before it. */
    private fun isNumberOfUnit(start: Int, end: Int): Boolean {
        val isAfterSign = start > 0 && tokens[start - 1] is Token.Symbol
        return end < tokens.size &&
            isUsedAs(start, end) { it is WordUse.Number || (it is WordUse.Role && !isAfterSign) } &&
            words.phrasesAt(end).none { phrase -> phrase.uses.any { it is WordUse.Role } } &&
            tokens.ends(end).any { next -> words.meanings.unitsAt(end, next).any { it.writtenAfter } } &&
            !isAfterNumber(start)
    }

    private fun isUsedAs(start: Int, end: Int, isUse: (WordUse) -> Boolean): Boolean =
        words.phrasesAt(start).any { it.end == end && it.uses.any(isUse) }

    private fun readingsAt(start: Int, span: Span) =
        tokens.ends(start).filter { tokens.span(start, it) == span }.flatMap { words.meanings.unitsAt(start, it) }.map {
            it.reading
        }

    private companion object {
        /** What a name costs whose words also have another use: its score is between a half and a third. */
        const val LATER = 150
    }
}

private fun Span.overlaps(other: Span): Boolean = start < other.end && other.start < end
