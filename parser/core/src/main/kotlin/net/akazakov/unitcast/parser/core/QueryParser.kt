package net.akazakov.unitcast.parser.core

import net.akazakov.unitcast.parser.core.catalog.Reading
import net.akazakov.unitcast.parser.core.catalog.UnitCatalog
import net.akazakov.unitcast.parser.core.catalog.UnitReading
import net.akazakov.unitcast.parser.core.language.LanguagePack
import net.akazakov.unitcast.parser.core.rule.Algebra
import net.akazakov.unitcast.parser.core.rule.ContextRule
import net.akazakov.unitcast.parser.core.rule.FunctionCalls
import net.akazakov.unitcast.parser.core.rule.MomentAlgebra
import net.akazakov.unitcast.parser.core.rule.OpenAngles
import net.akazakov.unitcast.parser.core.rule.RuleContext
import net.akazakov.unitcast.parser.core.search.Diagnosis
import net.akazakov.unitcast.parser.core.search.Limits
import net.akazakov.unitcast.parser.core.search.ReadingIndex
import net.akazakov.unitcast.parser.core.search.RuleParts
import net.akazakov.unitcast.parser.core.search.Search
import net.akazakov.unitcast.parser.core.search.SearchState
import net.akazakov.unitcast.parser.core.search.TooComplexException
import net.akazakov.unitcast.parser.core.search.UnitNameReader
import net.akazakov.unitcast.parser.core.search.Verdict
import net.akazakov.unitcast.parser.core.token.AfterDigits
import net.akazakov.unitcast.parser.core.token.LexicalCheck
import net.akazakov.unitcast.parser.core.token.Lexicon
import net.akazakov.unitcast.parser.core.token.NumberSuffixes
import net.akazakov.unitcast.parser.core.token.QueryWords
import net.akazakov.unitcast.parser.core.token.SilentWords
import net.akazakov.unitcast.parser.core.token.TokenList
import net.akazakov.unitcast.parser.core.token.Tokenizer
import net.akazakov.unitcast.parser.core.token.WordSplitter
import net.akazakov.unitcast.parser.core.token.silent
import net.akazakov.unitcast.parser.core.token.withoutSilentWords
import net.akazakov.unitcast.parser.core.tree.ambiguousPlaces
import net.akazakov.unitcast.parser.core.tree.openUnits
import java.time.temporal.ChronoUnit
import java.util.BitSet

/**
 * Finds out what a line of text says.
 *
 * The parser itself knows numbers, parentheses and arithmetic. Units come from the [catalog], words from the
 * [language] and the meaning of the words that depend on their context from the [rules]. It does not
 * calculate, and it depends on nothing but its arguments.
 *
 * Creating a parser builds indexes, so keep it. It is immutable and can be used by several threads.
 *
 * @throws IllegalArgumentException if two rules have the same identifier, or if a role of the language pack has no
 * rule.
 */
public class QueryParser(
    private val catalog: UnitCatalog,
    private val language: LanguagePack,
    rules: List<ContextRule>,
) {
    private val parts = RuleParts(rules)
    private val lexicon = Lexicon(catalog, language)
    private val tokenizer =
        Tokenizer(language.numberSyntax, language.ignoredEndings, lexicon::functionOf, lexicon::isAbbreviation)
    private val splitter = WordSplitter(lexicon)
    private val circular = language.constants.filter { it.isCircular }.map { it.constant }.toSet()

    init {
        val identifiers = rules.map { it.id }
        require(identifiers.distinct() == identifiers) { "rules with the same identifier: $identifiers" }
        val unknown = language.roles.map { it.role }.toSet() - parts.roles - silent
        require(unknown.isEmpty()) { "roles without a rule: $unknown" }
    }

    public fun parse(query: Query): ParseResult {
        val whole = Span(0, query.text.length)
        val tokens = if (query.text.length > Limits.CHARACTERS) null else tokenizer.tokenize(query.text, query.locale)
        return if (tokens == null || tokens.size > Limits.TOKENS) {
            ParseResult.Failure(ParseError(Reason.TooComplex, whole))
        } else {
            val preferred = query.seen.map { it.reading } + query.preferred
            // A preference chooses between meanings. A query that has one must not become an error.
            val attempts = listOf(preferred, emptyList()).distinct()
            val spoken = spokenTokens(tokens, query)
            val results = spoken.asSequence().flatMap { list -> attempts.map { list to it } }
                .map { (list, preference) -> parse(query, list, preference) }
            results.firstOrNull { it is ParseResult.Success } ?: results.first()
        }
    }

    /** The [tokens] as words with a meaning. Each list lacks more of the silent ones. */
    private fun spokenTokens(tokens: TokenList, query: Query): List<TokenList> {
        val words = wordsOf(tokens, query, emptyList())
        val known = LexicalCheck(lexicon, tokens, words, suffixesOf(tokens, words)).known()
        val pieces = splitter.split(tokens, known)
        val piecesInQuery = if (pieces === tokens) words else wordsOf(pieces, query, emptyList())
        return SilentWords.entries.map { withoutSilentWords(pieces, piecesInQuery, it) }
            .distinctBy { it.size }
    }

    private fun wordsOf(
        tokens: TokenList,
        query: Query,
        preferred: List<Reading>,
        after: AfterDigits = AfterDigits.EveryWord,
    ) = QueryWords(tokens, lexicon, query.locale.region, preferred, query.choices, after)

    private fun suffixesOf(tokens: TokenList, words: QueryWords) =
        NumberSuffixes(language.numberSuffixes, tokens, words)

    /** The words that give way to units after digits only apply if the query has no meaning without them. */
    private fun parse(query: Query, tokens: TokenList, preferred: List<Reading>): ParseResult {
        val result = parse(query, tokens, wordsOf(tokens, query, preferred, AfterDigits.UnitsFirst))
        val words = if (result is ParseResult.Success) null else wordsOf(tokens, query, preferred)
        val other = words?.takeIf { it.hasWordsBehindUnits }?.let { parse(query, tokens, it) }
        return other as? ParseResult.Success ?: result
    }

    private fun parse(query: Query, tokens: TokenList, words: QueryWords): ParseResult {
        val suffixes = suffixesOf(tokens, words)
        val error = LexicalCheck(lexicon, tokens, words, suffixes).error()
        return if (error != null) ParseResult.Failure(error) else search(query, tokens, words, suffixes)
    }

    private fun search(query: Query, tokens: TokenList, words: QueryWords, suffixes: NumberSuffixes): ParseResult {
        val readings = ReadingIndex()
        val angles = OpenAngles(catalog.angles, circular, query.choices, query.seen, query.preferred)
        val context = contextOf(query, angles)

        fun verdict(choices: List<ReadingChoice>): Verdict {
            val state = SearchState(tokens, words, suffixes, context)
            val names = UnitNameReader(tokens, words, suffixes, readings, choices)
            return Diagnosis(state, Search(state, names, parts, query.locale.dateOrder)).verdict()
        }
        return try {
            val verdict = verdict(query.choices)
            val tree = verdict.tree
            if (tree == null) {
                ParseResult.Failure(checkNotNull(verdict.error))
            } else {
                // The user can take a choice back, so its word keeps the readings that it had before.
                val spans = query.choices.map { it.span }.toSet()
                val before = if (spans.isEmpty()) verdict.alive else readings.at(spans, verdict(emptyList()).alive)
                val alive = BitSet().apply { or(verdict.alive) }.apply { or(before) }
                val open = tree.openUnits().map { AmbiguousWord(it.span, UnitReading(it.unit), angles.readings) }
                val words = readings.ambiguousWords(verdict.chosen, alive) + open + tree.ambiguousPlaces()
                ParseResult.Success(tree, words.sortedBy { it.span.start })
            }
        } catch (_: TooComplexException) {
            ParseResult.Failure(ParseError(Reason.TooComplex, Span(0, query.text.length)))
        }
    }

    private fun contextOf(query: Query, angles: OpenAngles): RuleContext {
        val now = query.now.truncatedTo(ChronoUnit.SECONDS).atZone(query.zone)
        val here = language.zones.nameOf(query.zone)
        val moments = MomentAlgebra(now, here, catalog.clock)
        val algebra = Algebra(moments, angles)
        return RuleContext(now, here, algebra, moments, FunctionCalls(algebra, angles), language, catalog)
    }
}
