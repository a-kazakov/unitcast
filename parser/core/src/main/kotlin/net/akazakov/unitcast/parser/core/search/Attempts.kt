package net.akazakov.unitcast.parser.core.search

import net.akazakov.unitcast.parser.core.ParseError
import net.akazakov.unitcast.parser.core.ParseResult
import net.akazakov.unitcast.parser.core.Query
import net.akazakov.unitcast.parser.core.ReadingChoice
import net.akazakov.unitcast.parser.core.Reason
import net.akazakov.unitcast.parser.core.Span
import net.akazakov.unitcast.parser.core.catalog.Reading
import net.akazakov.unitcast.parser.core.catalog.UnitCatalog
import net.akazakov.unitcast.parser.core.catalog.UnitReading
import net.akazakov.unitcast.parser.core.catalog.WordReading
import net.akazakov.unitcast.parser.core.language.LanguagePack
import net.akazakov.unitcast.parser.core.rule.Algebra
import net.akazakov.unitcast.parser.core.rule.FunctionCalls
import net.akazakov.unitcast.parser.core.rule.MomentAlgebra
import net.akazakov.unitcast.parser.core.rule.OpenAngles
import net.akazakov.unitcast.parser.core.rule.RuleContext
import net.akazakov.unitcast.parser.core.rule.menuOf
import net.akazakov.unitcast.parser.core.token.Change
import net.akazakov.unitcast.parser.core.token.LexicalCheck
import net.akazakov.unitcast.parser.core.token.Lexicon
import net.akazakov.unitcast.parser.core.token.MAX_PHRASE_TOKENS
import net.akazakov.unitcast.parser.core.token.NumberSuffixes
import net.akazakov.unitcast.parser.core.token.Precedence
import net.akazakov.unitcast.parser.core.token.Priorities
import net.akazakov.unitcast.parser.core.token.QueryWords
import net.akazakov.unitcast.parser.core.token.SpokenTokens
import net.akazakov.unitcast.parser.core.token.TokenList
import net.akazakov.unitcast.parser.core.token.WordLanguages
import net.akazakov.unitcast.parser.core.tree.Node
import net.akazakov.unitcast.parser.core.tree.ambiguousPlaces
import net.akazakov.unitcast.parser.core.tree.openUnits
import java.time.temporal.ChronoUnit
import java.util.BitSet

/** What the text says, and which units its words are in it. */
internal class Attempt(
    val result: ParseResult,
    /** The units of the tree. */
    val units: (Span) -> List<UnitReading> = { emptyList() },
    /** The units of all trees that are possible. */
    val possibleUnits: (Span) -> List<UnitReading> = { emptyList() },
) {
    val tree: Node? get() = (result as? ParseResult.Success)?.tree
}

/** The tree that the text would have with other choices, and the units of its words. */
internal class Variation(val tree: Node?, val units: (Span) -> List<UnitReading> = { emptyList() })

/**
 * Reads the [spoken] tokens of one [query] with different choices for its words. The [priorities] and the order of the
 * [languages] decide the others.
 */
internal class Attempts(
    private val query: Query,
    private val spoken: SpokenTokens,
    private val priorities: Priorities,
    private val lexicon: Lexicon,
    private val catalog: UnitCatalog,
    private val pack: LanguagePack,
    private val parts: RuleParts,
) {
    private val tokens = spoken.tokens
    private val languages = WordLanguages(tokens, lexicon, priorities)
    private val attempts = HashMap<List<Pair<Span, Reading>>, Attempt>()
    private val variations = HashMap<List<Pair<Span, Reading>>, Variation>()
    private val firstWords = HashMap<Precedence, QueryWords>()
    private val firstSearches = HashMap<Precedence, WordSearch>()
    private val circular = pack.constants.filter { it.isCircular }.map { it.constant }.toSet()
    private val angles = catalog.angles.all.mapTo(HashSet<Reading>()) { UnitReading(it) }

    /** What the text says with these [choices], and what its words could be besides. */
    fun read(choices: List<ReadingChoice>): Attempt = attempts.getOrPut(choices.map(::keyOf)) {
        attemptWith(choices, ::attempt) { it.tree != null }
    }

    /**
     * The tree with these [choices]. Whatever does not depend on the words with another choice comes from the first
     * search, so this is far less work than [read]. It has no tree if that is not an answer to the question.
     */
    fun variation(choices: List<ReadingChoice>): Variation = variations.getOrPut(choices.map(::keyOf)) {
        val variation = attemptWith(choices, ::variation) { it.tree != null }
        variation.takeIf { it.tree == null || spoken.isAnswer(it.tree) } ?: Variation(tree = null)
    }

    /** The words that give way to units after digits only apply if the query has no meaning without them. */
    private fun <T> attemptWith(
        choices: List<ReadingChoice>,
        read: (QueryWords, Precedence) -> T,
        hasMeaning: (T) -> Boolean,
    ): T {
        val attempt = read(wordsOf(choices, Precedence.UnitsFirst), Precedence.UnitsFirst)
        val words = if (hasMeaning(attempt)) null else wordsOf(choices, Precedence.EveryWord)
        val other = words?.takeIf { it.hasWordsBehindUnits }?.let { read(it, Precedence.EveryWord) }
        return other?.takeIf(hasMeaning) ?: attempt
    }

    fun wordsOf(choices: List<ReadingChoice>, precedence: Precedence): QueryWords {
        val first = firstWords[precedence]
        val changes = first?.let { changesBetween(it.choices, choices) }
        val earlier = first.takeIf { changes != null }
        return QueryWords(
            tokens,
            lexicon,
            priorities,
            choices,
            precedence,
            languages,
            earlier,
            changes.orEmpty(),
        ).also { firstWords.putIfAbsent(precedence, it) }
    }

    /** The words whose choices differ, or `null` if more than some words can have another meaning. */
    private fun changesBetween(before: List<ReadingChoice>, after: List<ReadingChoice>): List<Change>? {
        val (known, wanted) = listOf(before, after).map { it.map(::keyOf).toSet() }
        val different = before.filter { keyOf(it) !in wanted } + after.filter { keyOf(it) !in known }
        // The unit of an open angle belongs to no word.
        return if (different.any { it.reading in angles }) null else different.mapNotNull(::changeOf)
    }

    private fun keyOf(choice: ReadingChoice): Pair<Span, Reading> = choice.span to choice.reading

    /** What a [choice] changes, or `null` if there is no such word. */
    private fun changeOf(choice: ReadingChoice): Change? {
        val start = (0..<tokens.size).firstOrNull { tokens[it].span.start == choice.span.start } ?: return null
        val end = (start..<tokens.size).first { tokens[it].span.end >= choice.span.end || it == tokens.size - 1 }
        return Change(
            start,
            if (choice.reading is UnitReading) maxOf(start - MAX_PHRASE_TOKENS + 1, 0)..end else start..start,
        )
    }

    private fun errorOf(words: QueryWords): ParseError? =
        LexicalCheck(lexicon, tokens, words, NumberSuffixes(tokens, words), parts::isWord).error()

    private fun variation(words: QueryWords, precedence: Precedence): Variation {
        if (errorOf(words) != null) return Variation(tree = null)
        val first = firstSearches[precedence]
        val changes = first?.let { changesBetween(it.words.choices, words.choices) }
        val search = WordSearch(words, first.takeIf { changes != null }, changes.orEmpty())
        firstSearches.putIfAbsent(precedence, search)
        return try {
            val verdict = search.verdict()
            Variation(verdict.tree) { search.readings.unitsAt(it, verdict.chosen) }
        } catch (_: TooComplexException) {
            Variation(tree = null)
        }
    }

    private fun attempt(words: QueryWords, precedence: Precedence): Attempt {
        val error = errorOf(words)
        if (error != null) return Attempt(ParseResult.Failure(error))
        val search = WordSearch(words)
        firstSearches.putIfAbsent(precedence, search)
        return try {
            val verdict = search.verdict()
            val tree = verdict.tree
            if (tree == null) {
                Attempt(ParseResult.Failure(checkNotNull(verdict.error)))
            } else {
                val readings = search.readings
                val alive = search.withTakenBack(verdict.alive)
                val open = tree.openUnits().map(search.angles::menuOf)
                val ambiguous = readings.ambiguousWords(verdict.chosen, alive) + open + tree.ambiguousPlaces()
                Attempt(
                    ParseResult.Success(tree, ambiguous),
                    { readings.unitsAt(it, verdict.chosen) },
                    { readings.unitsAt(it, alive) },
                )
            }
        } catch (_: TooComplexException) {
            Attempt(ParseResult.Failure(ParseError(Reason.TooComplex, Span(0, query.text.length))))
        }
    }

    /** One search with these [words], after an [earlier] one from which it differs by the [changes]. */
    private inner class WordSearch(
        val words: QueryWords,
        private val earlier: WordSearch? = null,
        private val changes: List<Change> = emptyList(),
    ) {
        val readings: ReadingIndex = earlier?.readings ?: ReadingIndex()
        val angles: OpenAngles = OpenAngles(catalog.angles, circular, words.choices, query.seen, priorities)
        private val context = contextOf(angles)
        private val findings: Findings = Findings(words.reach, earlier?.findings, changes)

        /** The meaning of a word that does not denote a unit only decides which language comes first. */
        private val units = words.choices.filter { it.reading !is WordReading }

        fun verdict(): Verdict = verdict(units, findings)

        private fun verdict(choices: List<ReadingChoice>, findings: Findings): Verdict {
            val suffixes = NumberSuffixes(tokens, words)
            val state = SearchState(tokens, words, suffixes, context, findings)
            val names = UnitNameReader(tokens, words, suffixes, readings, findings, choices)
            return Diagnosis(state, Search(state, names, parts, query.locale.dateOrder)).verdict()
        }

        /** The user can take a choice back, so its word keeps the readings besides [alive] that it had before. */
        fun withTakenBack(alive: BitSet): BitSet {
            val spans = units.map { it.span }.toSet()
            if (spans.isEmpty()) return alive
            val before = verdict(emptyList(), Findings(words.reach)).alive
            return BitSet().apply { or(alive) }.apply { or(readings.at(spans, before)) }
        }
    }

    private fun contextOf(angles: OpenAngles): RuleContext {
        val now = query.now.truncatedTo(ChronoUnit.SECONDS).atZone(query.zone)
        val here = pack.zones.nameOf(query.zone)
        val moments = MomentAlgebra(now, here, catalog.clock)
        val algebra = Algebra(moments, angles)
        return RuleContext(now, here, algebra, moments, FunctionCalls(algebra, angles), pack, catalog)
    }
}
