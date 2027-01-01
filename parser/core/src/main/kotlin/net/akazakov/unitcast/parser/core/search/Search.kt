package net.akazakov.unitcast.parser.core.search

import net.akazakov.unitcast.parser.core.DateOrder
import net.akazakov.unitcast.parser.core.Span
import net.akazakov.unitcast.parser.core.language.NumberWord
import net.akazakov.unitcast.parser.core.language.WordRole
import net.akazakov.unitcast.parser.core.rule.Follower
import net.akazakov.unitcast.parser.core.rule.Level
import net.akazakov.unitcast.parser.core.rule.LiteralScope
import net.akazakov.unitcast.parser.core.rule.Operand
import net.akazakov.unitcast.parser.core.rule.PostfixLevel
import net.akazakov.unitcast.parser.core.rule.RuleContext
import net.akazakov.unitcast.parser.core.rule.ScopeMatch
import net.akazakov.unitcast.parser.core.rule.WordMatch
import net.akazakov.unitcast.parser.core.rule.WrittenUnit
import net.akazakov.unitcast.parser.core.token.Token
import net.akazakov.unitcast.parser.core.token.WordUse
import net.akazakov.unitcast.parser.core.token.monthAt
import net.akazakov.unitcast.parser.core.token.weekdayAt
import net.akazakov.unitcast.parser.core.tree.NamedZone
import net.akazakov.unitcast.parser.core.tree.Operator

/**
 * Finds all meanings of a query at once.
 *
 * It is a recursive descent over the levels of the grammar in which every step returns a set of typed
 * candidates. The results for each level and start are remembered, and equal types are merged, so the work
 * grows with the length of the text and not with the number of combinations of readings.
 */
internal class Search(
    private val state: SearchState,
    names: UnitNameReader,
    parts: RuleParts,
    private val dateOrder: DateOrder,
) {
    private val tokens = state.tokens
    private val units = UnitReader(state, names, parts.unitJoins, parts.conversions)
    private val calls = CallReader(state, units, ::expressions, parts.unitLists.map { it.role })
    private val primaries = PrimaryReader(state, units, calls, ::expressions, parts.literals, ::Scope)
    private val powers = PowerReader(state, units, primaries, calls, parts.postfix[PostfixLevel.Number].orEmpty())
    private val conversions = ConversionReader(state, units, parts, ::Scope)
    private val chains = InfixReader(state, units, conversions, ::expressions, parts, ::Scope)

    /** All values at [start] that consist of constructs of this [level] or a tighter one. */
    fun expressions(level: Level, start: Int): List<Candidate> = state.findings.expressions(level).getOrPut(start) {
        when (level) {
            Level.Unary -> signed(start)
            Level.Power -> powers.values(start)
            Level.Phrase -> state.budget.nested { chains.chains(level, start) }
            else -> chains.chains(level, start)
        }
    }

    /** Whether some value starts at the token [index]. */
    fun startsValue(index: Int): Boolean =
        index < tokens.size && (primaries.primaries(index) + calls.prefixCallsAt(index)).isNotEmpty()

    private fun signed(start: Int): List<Candidate> {
        val negative = state.operatorEnd(start, Operator.Subtract)
        val positive = (start + 1).takeIf { tokens.isSymbol(start, "+") }
        return when {
            negative != null -> {
                // A word for the sign can have another meaning at the beginning of a phrase.
                val phrases = if (tokens[start] is Token.Word) expressions(Level.Neighbour, start) else emptyList()
                phrases + state.budget.nested { expressions(Level.Unary, negative) }.map { state.negated(start, it) }
            }

            positive != null -> state.budget.nested { expressions(Level.Unary, positive) }

            else -> calls.prefixCallsAt(start) + expressions(Level.Neighbour, start)
        }
    }

    private inner class Scope(override val start: Int) : LiteralScope {
        override val context: RuleContext get() = state.context
        override val dateOrder: DateOrder get() = this@Search.dateOrder

        override fun token(index: Int): Token = tokens[index]

        override fun span(from: Int, end: Int): Span = tokens.span(from, end)

        override fun roleAt(index: Int, role: WordRole): WordMatch<Int?>? = state.words.roleAt(index, role)

        override fun followerAt(index: Int): Follower? {
            val isNumberPart = tokens[index] is Token.Superscript ||
                state.operatorEnd(index, Operator.Power) != null ||
                state.words.find<WordUse.PowerSuffix, Int>(index) { it.exponent } != null ||
                state.words.functions.suffixAt(index) != null ||
                state.suffixes.suffixAloneAt(index) != null ||
                powers.isFactorAt(index)
            return when {
                isNumberPart -> Follower.NumberPart
                Operator.entries.any { state.operatorEnd(index, it) != null } -> Follower.Operator
                else -> null
            }
        }

        override fun numberWordAt(index: Int): WordMatch<NumberWord>? = state.words.numberWordAt(index)

        override fun monthAt(index: Int): WordMatch<Int>? = state.words.monthAt(index)

        override fun weekdayAt(index: Int): WordMatch<Int>? = state.words.weekdayAt(index)

        override fun zoneAt(index: Int): WordMatch<NamedZone>? = state.words.zoneAt(index)

        override fun unitsAt(index: Int): List<ScopeMatch<WrittenUnit>> = units.unitsAt(index)

        override fun unitNamesAt(index: Int): List<ScopeMatch<WrittenUnit>> = units.powers.at(index)

        override fun expressionsAt(index: Int): List<ScopeMatch<Operand>> {
            require(index > start) { "a phrase cannot begin with itself" }
            return expressions(Level.Sum, index)
        }
    }
}
