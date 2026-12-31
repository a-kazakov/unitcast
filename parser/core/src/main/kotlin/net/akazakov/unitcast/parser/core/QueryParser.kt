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
import net.akazakov.unitcast.parser.core.token.TokenList
import net.akazakov.unitcast.parser.core.token.Tokenizer
import net.akazakov.unitcast.parser.core.token.WordSplitter
import net.akazakov.unitcast.parser.core.token.silent
import net.akazakov.unitcast.parser.core.token.withoutSilentWords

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
            val readers = spokenTokens(tokens, query, attempts.first()).asSequence().flatMap { list ->
                attempts.map { QueryReader(query.choices, Attempts(query, list, it, lexicon, catalog, pack, parts)) }
            }
            val results = readers.map { it.read() }
            results.firstOrNull { it is ParseResult.Success } ?: results.first()
        }
    }

    /** The [tokens] as words with a meaning. Each list lacks more of the silent ones. */
    private fun spokenTokens(tokens: TokenList, query: Query, priorities: Priorities): List<TokenList> {
        fun wordsOf(list: TokenList) = QueryWords(list, lexicon, priorities, query.choices, Precedence.EveryWord)
        val words = wordsOf(tokens)
        val known = LexicalCheck(lexicon, tokens, words, NumberSuffixes(tokens, words)).known()
        val pieces = splitter.split(tokens, known)
        val piecesInQuery = if (pieces === tokens) words else wordsOf(pieces)
        return SilentWords.entries.map { withoutSilentWords(pieces, piecesInQuery, it) }
            .distinctBy { list -> (0..<list.size).map { list[it].span } }
    }
}
