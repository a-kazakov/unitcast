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
    fun read(): ParseResult = preferring().result()

    /** The reader for the same query that knows which of the readings that the user prefers fit it. */
    private fun preferring(): QueryReader {
        val disputed = attempts.languages.disputed().ifEmpty { return this }
        val choices = workingChoices()
        val usable = disputed.mapValues { (span, meanings) -> usableAt(span, meanings, choices) }
        val preferred = attempts.with(usable)
        val isSame = disputed.values.map(::orderOf) == preferred.languages.disputed().values.map(::orderOf)
        return if (isSame) this else QueryReader(picked, preferred)
    }

    private fun orderOf(meanings: List<Meaning>) = meanings.map { it.language }

    /** What the word at [span] can be in this query, whichever of the languages comes first. */
    private fun usableAt(span: Span, meanings: List<Meaning>, choices: List<ReadingChoice>): Set<Reading> {
        val words = meanings.map { it.word }.distinct().takeIf { it.size > 1 }.orEmpty().filterNotNull()
        val others = choices.filter { it.span != span }
        return words.mapNotNullTo(HashSet<Reading>()) { word ->
            val attempt = attempts.read(others + ReadingChoice(span, word))
            attempt.units(span).firstOrNull() ?: word.takeIf { attempt.tree != null }
        } + attempts.read(choices).possibleUnits(span)
    }

    /** The choices of the user, and what else the text needs to have a meaning. */
    private fun workingChoices(): List<ReadingChoice> {
        val first = attempts.read(picked)
        return if (first.tree == null) picked + listOfNotNull(correctionOf(first)) else picked
    }

    private fun result(): ParseResult {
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
        ) { attempts.read(it).tree }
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
            .find { attempts.read(picked + it).tree != null }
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
            val other = if (isNow) attempt else attempts.read(others + ReadingChoice(span, reading))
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
