package net.akazakov.unitcast.parser.core

import net.akazakov.unitcast.parser.core.catalog.UnitCatalog
import net.akazakov.unitcast.parser.core.language.LanguagePack
import net.akazakov.unitcast.parser.core.rule.ContextRule
import net.akazakov.unitcast.parser.core.search.Attempts
import net.akazakov.unitcast.parser.core.search.Limits
import net.akazakov.unitcast.parser.core.search.QueryReader
import net.akazakov.unitcast.parser.core.search.RuleParts
import net.akazakov.unitcast.parser.core.token.LexicalCheck
import net.akazakov.unitcast.parser.core.token.Lexicon
import net.akazakov.unitcast.parser.core.token.NumberSuffixes
import net.akazakov.unitcast.parser.core.token.Precedence
import net.akazakov.unitcast.parser.core.token.Priorities
import net.akazakov.unitcast.parser.core.token.QueryWords
import net.akazakov.unitcast.parser.core.token.Relations
import net.akazakov.unitcast.parser.core.token.SilentWords
import net.akazakov.unitcast.parser.core.token.SpokenTokens
import net.akazakov.unitcast.parser.core.token.TokenList
import net.akazakov.unitcast.parser.core.token.Tokenizer
import net.akazakov.unitcast.parser.core.token.WordSplitter
import net.akazakov.unitcast.parser.core.token.silent
import net.akazakov.unitcast.parser.core.token.withoutSilentWords
import net.akazakov.unitcast.parser.core.tree.Convert

/**
 * Finds out what a line of text says.
 *
 * The parser itself knows numbers, parentheses and arithmetic. Units come from the [catalog], words from the
 * [pack] and the meaning of the words that depend on their context from the [rules]. It does not
 * calculate, and it depends on nothing but its arguments.
 *
 * Creating a parser builds indexes, so keep it. It is immutable and can be used by several threads.
 *
 * @throws IllegalArgumentException if two rules have the same identifier, or if a role of the language pack has no
 * rule.
 */
public class QueryParser(private val catalog: UnitCatalog, private val pack: LanguagePack, rules: List<ContextRule>) {
    private val parts = RuleParts(rules)
    private val lexicon = Lexicon(catalog, pack, Relations(parts.relations))
    private val tokenizer =
        Tokenizer(pack.numberSyntax, pack.ignoredEndings, lexicon::functionOf, lexicon::isAbbreviation)
    private val splitter = WordSplitter(lexicon)
    private val languages = pack.languages.map { it.code }

    init {
        val identifiers = rules.map { it.id }
        require(identifiers.distinct() == identifiers) { "rules with the same identifier: $identifiers" }
        val unknown = pack.languages.flatMap { it.roles }.map { it.role }.toSet() - parts.roles - silent
        require(unknown.isEmpty()) { "roles without a rule: $unknown" }
    }

    public fun parse(query: Query): ParseResult {
        val whole = Span(0, query.text.length)
        val tokens = if (query.text.length > Limits.CHARACTERS) null else tokenizer.tokenize(query.text, query.locale)
        return if (tokens == null || tokens.size > Limits.TOKENS) {
            ParseResult.Failure(ParseError(Reason.TooComplex, whole))
        } else {
            // A habit chooses between meanings. A query that has one must not become an error.
            val usual = Priorities(languages, query.locale.region, local = query.local)
            val personal = Priorities(
                languages,
                query.locale.region,
                query.preferred,
                query.seen,
                query.languages,
                query.local,
            )
            val hasHabits = query.preferred.isNotEmpty() || query.seen.isNotEmpty() || query.languages.isNotEmpty()
            val attempts = if (hasHabits) listOf(personal, usual) else listOf(usual)
            val results = spokenTokens(tokens, query, attempts.first()).asSequence().flatMap { spoken ->
                attempts.map { priorities ->
                    val readings = Attempts(query, spoken.tokens, priorities, lexicon, catalog, pack, parts)
                    QueryReader(query.choices, readings).read().takeUnless { spoken.lacksQuestion && !it.isConversion }
                }
            }
            results.firstMeaning(whole)
        }
    }

    /** The [tokens] as words with a meaning. Each list lacks more of the silent ones. */
    private fun spokenTokens(tokens: TokenList, query: Query, priorities: Priorities): List<SpokenTokens> {
        fun wordsOf(list: TokenList) = QueryWords(list, lexicon, priorities, query.choices, Precedence.EveryWord)
        val words = wordsOf(tokens)
        val known = LexicalCheck(lexicon, tokens, words, NumberSuffixes(tokens, words), parts::isWord).known()
        val pieces = splitter.split(tokens, known)
        val piecesInQuery = if (pieces === tokens) words else wordsOf(pieces)
        return SilentWords.entries.map { withoutSilentWords(pieces, piecesInQuery, it) }
            .distinctBy { spoken -> (0..<spoken.tokens.size).map { spoken.tokens[it].span } }
    }
}

/** Whether this is a conversion, which a question for the number of a unit asks for, or an error. */
private val ParseResult.isConversion: Boolean get() = this !is ParseResult.Success || tree is Convert

/**
 * The first one of the results that is a meaning, or else an error for the [whole] query. A `null` has a meaning that
 * is no answer to the question in the query.
 */
private fun Sequence<ParseResult?>.firstMeaning(whole: Span): ParseResult {
    val errors = mutableListOf<ParseResult?>()
    for (result in this) {
        if (result is ParseResult.Success) return result
        errors += result
    }
    return if (null in errors) {
        ParseResult.Failure(ParseError(Reason.IncompatibleUnits, whole))
    } else {
        checkNotNull(errors.first())
    }
}
