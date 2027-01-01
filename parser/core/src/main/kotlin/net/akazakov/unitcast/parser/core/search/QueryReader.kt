package net.akazakov.unitcast.parser.core.search

import net.akazakov.unitcast.parser.core.AmbiguousWord
import net.akazakov.unitcast.parser.core.ParseResult
import net.akazakov.unitcast.parser.core.ReadingChoice
import net.akazakov.unitcast.parser.core.Reason
import net.akazakov.unitcast.parser.core.Span
import net.akazakov.unitcast.parser.core.catalog.Reading
import net.akazakov.unitcast.parser.core.catalog.UnitReading
import net.akazakov.unitcast.parser.core.token.Meaning
import net.akazakov.unitcast.parser.core.token.Precedence
import net.akazakov.unitcast.parser.core.tree.Node
import net.akazakov.unitcast.parser.core.tree.hasSameMeaningAs

/** Finds the meaning of a query with these [picked] readings, and the words that could mean something else. */
internal class QueryReader(private val picked: List<ReadingChoice>, private val attempts: Attempts) {
    /** The choices of the user, and what else the text needs to have a meaning. */
    private fun workingChoices(): List<ReadingChoice> {
        val first = attempts.read(picked)
        return if (first.tree == null) picked + listOfNotNull(correctionOf(first)) else picked
    }

    fun read(): ParseResult {
        val choices = workingChoices()
        val attempt = attempts.read(choices)
        val result = attempt.result as? ParseResult.Success ?: return attempt.result
        val words = attempts.wordsOf(choices, Precedence.EveryWord)
        val contested = words.meanings.contested().mapNotNull { (span, meanings) ->
            alternatives(span, meanings, choices, attempt)
        }
        val spans = contested.map { it.span }.toSet()
        val others = result.ambiguousWords.filterNot { it.span in spans }
        return ParseResult.Success(
            result.tree,
            (contested + others).sortedBy { it.span.start },
            words.meanings.usedLanguages(),
        ) { attempts.variation(it).tree }
    }

    /**
     * What a word has to mean if the text makes no sense the way the best language of this word reads it, or `null`.
     */
    private fun correctionOf(failed: Attempt): ReadingChoice? {
        val reason = (failed.result as ParseResult.Failure).error.reason
        if (reason == Reason.Incomplete || reason == Reason.TooComplex) return null
        val spans = picked.map { it.span }
        return attempts.wordsOf(picked, Precedence.EveryWord).meanings.contested().filter { (span) -> span !in spans }
            .flatMap { (span, meanings) ->
                val best = meanings.first().word
                meanings.mapNotNull { it.word }.distinct().filter { it != best }.map { ReadingChoice(span, it) }
            }
            .find { attempts.variation(picked + it).tree != null }
    }

    /**
     * The word at [span] with what it is for each language if this language comes first. A query that says the same for
     * all of them has no choice.
     */
    private fun alternatives(
        span: Span,
        meanings: List<Meaning>,
        choices: List<ReadingChoice>,
        attempt: Attempt,
    ): AmbiguousWord? {
        val (own, others) = choices.partition { it.span == span }
        val now = if (own.isEmpty()) meanings.first().word else own.first().reading
        val possible = attempt.possibleUnits(span)
        val current = attempt.units(span).firstOrNull()
        val trees = LinkedHashMap<Reading, Node>()
        for (reading in meanings.flatMap { it.word?.let(::listOf) ?: it.units.filter(possible::contains) }.distinct()) {
            val isNow = reading == now || reading == current
            val other = if (isNow) {
                Variation(attempt.tree, attempt.units)
            } else {
                attempts.variation(
                    others + ReadingChoice(span, reading),
                )
            }
            val tree = other.tree
            if (tree != null && trees.values.none(tree::hasSameMeaningAs)) {
                trees.putIfAbsent(other.units(span).firstOrNull() ?: reading, tree)
            }
        }
        val selected = trees.keys.find { trees.getValue(it).hasSameMeaningAs(checkNotNull(attempt.tree)) }
        val options = trees.keys + possible.filter { selected is UnitReading && selected == current }
        return if (selected == null || options.size < 2) null else AmbiguousWord(span, selected, options.toList())
    }
}
