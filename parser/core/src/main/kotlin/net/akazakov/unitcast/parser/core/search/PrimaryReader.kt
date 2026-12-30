package net.akazakov.unitcast.parser.core.search

import net.akazakov.unitcast.parser.core.rule.Level
import net.akazakov.unitcast.parser.core.rule.LiteralPart
import net.akazakov.unitcast.parser.core.rule.LiteralScope
import net.akazakov.unitcast.parser.core.rule.Operand
import net.akazakov.unitcast.parser.core.rule.Outcome
import net.akazakov.unitcast.parser.core.rule.ValueType
import net.akazakov.unitcast.parser.core.token.Token
import net.akazakov.unitcast.parser.core.token.WordUse
import net.akazakov.unitcast.parser.core.tree.Constant
import net.akazakov.unitcast.parser.core.tree.ConstantValue
import net.akazakov.unitcast.parser.core.tree.NumberLiteral

/** Reads values that no operator splits: numbers, phrases of rules, constants, calls and parentheses. */
internal class PrimaryReader(
    private val state: SearchState,
    private val units: UnitReader,
    private val calls: CallReader,
    private val source: ExpressionSource,
    private val literals: List<LiteralPart>,
    private val scopeAt: (Int) -> LiteralScope,
) {
    private val tokens = state.tokens

    fun primaries(start: Int): List<Candidate> = state.budget.nested {
        if (start >= tokens.size) listOf(state.hole()) else read(start).also { if (it.isEmpty()) state.stopAt(start) }
    }

    private fun read(start: Int): List<Candidate> {
        val phrases = literalsAt(start)
        val numbers = if (phrases.isEmpty()) numbersAt(start) else emptyList()
        val others = quantitiesAfterUnit(start) + constantsAt(start) + calls.callsAt(start) + groupsAt(start)
        return phrases + numbers + others
    }

    private fun literalsAt(start: Int): List<Candidate> {
        val scope = scopeAt(start)
        return literals.flatMap { it.read(scope) }.map { match ->
            val cause = match.cause
            if (cause == null) {
                state.candidate(start, match.end, match.outcome, match.evidence)
            } else {
                broken(match.end, cause, match.evidence)
            }
        }
    }

    private fun numbersAt(start: Int): List<Candidate> {
        val number = tokens[start] as? Token.Number ?: return emptyList()
        val plain = NumberLiteral(number.value, number.digits.removeSuffix("."), number.span)
        return listOf(numberCandidate(start + 1, plain)) + listOfNotNull(withSuffix(start, needsUnit = false))
    }

    /** The number at [index] multiplied by the letters that are attached to it. */
    private fun withSuffix(index: Int, needsUnit: Boolean): Candidate? {
        val suffix = state.suffixes.suffixAt(index + 1)?.takeIf { needsUnit || !it.needsUnitBefore }
        val number = tokens[index] as? Token.Number
        return if (suffix == null || number == null) {
            null
        } else {
            val span = tokens.span(index, index + 2)
            numberCandidate(index + 2, NumberLiteral(number.value * suffix.factor, written = null, span))
        }
    }

    private fun numberCandidate(end: Int, node: NumberLiteral): Candidate =
        good(end, Operand(node, ValueType.Number), Evidence.None)

    /** A unit that is written before its number, and the units that continue it after the number. */
    private fun quantitiesAfterUnit(start: Int): List<Candidate> = units.unitsBeforeNumber(start).flatMap { unit ->
        val number = withSuffix(unit.end, needsUnit = true) ?: numbersAt(unit.end).first()
        units.withFollowingUnits(listOf(good(number.end, checkNotNull(unit.value), unit.evidence))).map { whole ->
            val value = whole.value
            if (value == null) {
                broken(whole.end, checkNotNull(whole.error), whole.evidence)
            } else {
                val quantity = state.context.algebra.quantity(checkNotNull(number.value), value)
                state.candidate(start, whole.end, quantity, whole.evidence)
            }
        }
    }

    private fun constantsAt(start: Int): List<Candidate> {
        val word = state.words.find<WordUse.Mathematical, Constant>(start) { it.constant }
        return listOfNotNull(word).map {
            val node = ConstantValue(it.value, tokens.span(start, it.end))
            state.candidate(start, it.end, Outcome.Accepted(Operand(node, ValueType.Number)), Evidence.None)
        }
    }

    /** Anything in parentheses. */
    private fun groupsAt(start: Int): List<Candidate> {
        if (!tokens.isSymbol(start, "(")) return emptyList()
        return source.expressions(Level.Conversion, start + 1).mapNotNull { inner ->
            when {
                inner.end >= tokens.size -> broken(tokens.size, state.incomplete, inner.evidence)

                tokens.isSymbol(inner.end, ")") ->
                    Candidate(inner.end + 1, inner.value?.grouped(), inner.error, inner.evidence)

                else -> null.also { state.stopAt(inner.end) }
            }
        }
    }
}
