package net.akazakov.unitcast.parser.core.search

import net.akazakov.unitcast.parser.core.AmbiguousWord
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
import net.akazakov.unitcast.parser.core.token.LexicalCheck
import net.akazakov.unitcast.parser.core.token.Lexicon
import net.akazakov.unitcast.parser.core.token.NumberSuffixes
import net.akazakov.unitcast.parser.core.token.Precedence
import net.akazakov.unitcast.parser.core.token.Priorities
import net.akazakov.unitcast.parser.core.token.QueryWords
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

/**
 * Reads the [tokens] of one [query] with different choices for its words. The [priorities] and the order of the
 * [languages] decide the others.
 */
internal class Attempts(
    private val query: Query,
    private val tokens: TokenList,
    private val priorities: Priorities,
    private val lexicon: Lexicon,
    private val catalog: UnitCatalog,
    private val pack: LanguagePack,
    private val parts: RuleParts,
    val languages: WordLanguages = WordLanguages(tokens, lexicon, query.locale.region, priorities),
) {
    private val attempts = HashMap<List<Pair<Span, Reading>>, Attempt>()
    private val circular = pack.constants.filter { it.isCircular }.map { it.constant }.toSet()

    fun read(choices: List<ReadingChoice>): Attempt =
        attempts.getOrPut(choices.map { it.span to it.reading }) { attemptWith(choices) }

    /** The words that give way to units after digits only apply if the query has no meaning without them. */
    private fun attemptWith(choices: List<ReadingChoice>): Attempt {
        val attempt = read(choices, wordsOf(choices, Precedence.UnitsFirst))
        val words = if (attempt.tree != null) null else wordsOf(choices, Precedence.EveryWord)
        val other = words?.takeIf { it.hasWordsBehindUnits }?.let { read(choices, it) }
        return other?.takeIf { it.tree != null } ?: attempt
    }

    fun wordsOf(choices: List<ReadingChoice>, precedence: Precedence): QueryWords =
        QueryWords(tokens, lexicon, query.locale.region, priorities, choices, precedence, languages)

    private fun read(choices: List<ReadingChoice>, words: QueryWords): Attempt {
        val suffixes = NumberSuffixes(tokens, words)
        val error = LexicalCheck(lexicon, tokens, words, suffixes).error()
        return if (error != null) Attempt(ParseResult.Failure(error)) else search(choices, words, suffixes)
    }

    private fun search(choices: List<ReadingChoice>, words: QueryWords, suffixes: NumberSuffixes): Attempt {
        val readings = ReadingIndex()
        val angles = OpenAngles(catalog.angles, circular, choices, query.seen, query.preferred)
        val context = contextOf(angles)
        // The meaning of a word that does not denote a unit only decides which language comes first.
        val units = choices.filter { it.reading !is WordReading }

        fun verdict(choices: List<ReadingChoice>): Verdict {
            val state = SearchState(tokens, words, suffixes, context)
            val names = UnitNameReader(tokens, words, suffixes, readings, choices)
            return Diagnosis(state, Search(state, names, parts, query.locale.dateOrder)).verdict()
        }
        return try {
            val verdict = verdict(units)
            val tree = verdict.tree
            if (tree == null) {
                Attempt(ParseResult.Failure(checkNotNull(verdict.error)))
            } else {
                // The user can take a choice back, so its word keeps the readings that it had before.
                val spans = units.map { it.span }.toSet()
                val before = if (spans.isEmpty()) verdict.alive else readings.at(spans, verdict(emptyList()).alive)
                val alive = BitSet().apply { or(verdict.alive) }.apply { or(before) }
                val open = tree.openUnits().map { AmbiguousWord(it.span, UnitReading(it.unit), angles.readings) }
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

    private fun contextOf(angles: OpenAngles): RuleContext {
        val now = query.now.truncatedTo(ChronoUnit.SECONDS).atZone(query.zone)
        val here = pack.zones.nameOf(query.zone)
        val moments = MomentAlgebra(now, here, catalog.clock)
        val algebra = Algebra(moments, angles)
        return RuleContext(now, here, algebra, moments, FunctionCalls(algebra, angles), pack, catalog)
    }

    /** Attempts with the same query, for which only the readings [usable] in it count among the preferred ones. */
    fun with(usable: Map<Span, Set<Reading>>): Attempts {
        val languages = WordLanguages(tokens, lexicon, query.locale.region, priorities, usable)
        return Attempts(query, tokens, priorities, lexicon, catalog, pack, parts, languages)
    }
}
