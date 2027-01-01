package net.akazakov.unitcast.parser.core.search

import net.akazakov.unitcast.parser.core.catalog.TemplateFactor
import net.akazakov.unitcast.parser.core.rule.Level
import net.akazakov.unitcast.parser.core.rule.LiteralPart
import net.akazakov.unitcast.parser.core.rule.LiteralScope
import net.akazakov.unitcast.parser.core.rule.Operand
import net.akazakov.unitcast.parser.core.rule.Outcome
import net.akazakov.unitcast.parser.core.rule.ScopeMatch
import net.akazakov.unitcast.parser.core.rule.ValueType
import net.akazakov.unitcast.parser.core.rule.WrittenUnit
import net.akazakov.unitcast.parser.core.token.Token
import net.akazakov.unitcast.parser.core.token.constantAt
import net.akazakov.unitcast.parser.core.token.isInsidePhrase
import net.akazakov.unitcast.parser.core.tree.ConstantValue
import net.akazakov.unitcast.parser.core.tree.NumberLiteral
import net.akazakov.unitcast.parser.core.tree.Operator
import java.math.BigDecimal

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
        // Digits with a colon are never a plain number, whatever they mean. A phrase may end inside of a longer one.
        val isOnlyPhrase = tokens.isSymbol(start + 1, ":") ||
            phrases.any { !it.evidence.isLastResort && !state.words.isInsidePhrase(start + 1, it.end) }
        val numbers = if (phrases.isEmpty() || !isOnlyPhrase) numbersAt(start) else emptyList()
        val others = quantitiesAfterUnit(start) + constantsAt(start) + calls.callsAt(start) + groupsAt(start) +
            units.numbered.quotientsAt(start).mapNotNull { state.oneOf(it, start) }
        return phrases + numbers + others + calls.rootsAt(start) { numbersAt(it) + constantsAt(it) } +
            state.factorsAt(start, units)
    }

    private fun literalsAt(start: Int): List<Candidate> {
        val scope = scopeAt(start)
        return literals.flatMap { it.read(scope) }.map { match ->
            val cause = match.cause
            val isUnlikely = (start + 1..<match.end).any(state.words::isUnlikelyNumber)
            val evidence = match.evidence +
                if (isUnlikely) Evidence.lastResort() + Evidence.of(Likelihood.SecondReading) else Evidence.None
            if (cause == null) {
                state.candidate(start, match.end, match.outcome, evidence)
            } else {
                broken(match.end, cause, evidence)
            }
        }
    }

    private fun numbersAt(start: Int): List<Candidate> {
        val number = tokens[start] as? Token.Number ?: return emptyList()
        val plain = NumberLiteral(number.value, number.digits.removeSuffix("."), number.span)
        val isAlone = state.suffixes.suffixAloneAt(start + 1) != null
        val multiplied = when {
            !state.suffixes.isSuffix(start + 1) || isConversion(start + 1, canBeSame = !isAlone) -> null
            else -> withSuffix(start, if (isAlone) Evidence.None else Evidence.lastResort())
        }
        return listOfNotNull(numberCandidate(start + 1, plain, Evidence.None), multiplied)
    }

    /**
     * Whether the token at [index] is a unit that converts to the unit after it: `5 blips blops`. Only if it
     * [canBeSame], the second one may be the same unit.
     */
    private fun isConversion(index: Int, canBeSame: Boolean): Boolean {
        val rare = state.words.meanings.unitsAt(index, index + 1).filter { it.isUnlikely }.map { it.reading.factors }
        val likely = units.unitsAt(index).filterNot { it.evidence.isLastResort }.mapNotNull { it.value }
        val sources = likely.filterNot { source ->
            source.isPart || source.expression.factors.map { TemplateFactor(it.unit, it.exponent) } in rare
        }
        val targets = units.unitsAt(index + 1).mapNotNull { it.value }.filterNot { it.isPart }
        return sources.any { source ->
            targets.any { target ->
                source.type.dimension == target.type.dimension &&
                    (canBeSame || source.idsAndPowers != target.idsAndPowers)
            }
        }
    }

    private val WrittenUnit.idsAndPowers get() = expression.factors.map { it.unit to it.exponent }

    /** The number at [index] multiplied by the letters after it. */
    private fun withSuffix(index: Int, evidence: Evidence): Candidate? {
        val suffix = state.suffixes.suffixAt(index + 1)
        val number = tokens[index] as? Token.Number
        return if (suffix == null || number == null) {
            null
        } else {
            val span = tokens.span(index, index + 2)
            numberCandidate(index + 2, NumberLiteral(number.value * suffix.factor, written = null, span), evidence)
        }
    }

    /** A unit that is written before its number, and the units that continue it after the number. */
    private fun quantitiesAfterUnit(start: Int): List<Candidate> = units.unitsBeforeNumber(start).flatMap { unit ->
        amountsAt(unit.end).flatMap { number -> quantitiesOf(start, unit, number) }
    }

    private fun quantitiesOf(start: Int, unit: ScopeMatch<WrittenUnit>, number: Candidate): List<Candidate> {
        val magnitude = number.value ?: return listOf(number)
        val evidence = unit.evidence + number.evidence
        val value = checkNotNull(unit.value)
        val divides = value.expression.factors.all { it.exponent < 0 }
        val alone = if (divides) emptyList() else units.withFollowingUnits(listOf(good(number.end, value, evidence)))
        val around = units.unitsAround(good(unit.end, value, evidence), number.end)
        return (alone + around).map { whole ->
            val value = whole.value
            if (value == null) {
                broken(whole.end, checkNotNull(whole.error), whole.evidence)
            } else {
                state.candidate(start, whole.end, state.context.algebra.quantity(magnitude, value), whole.evidence)
            }
        }
    }

    /** Every plain number that can stand after its unit: digits, a phrase, a call, parentheses, also with a sign. */
    private fun amountsAt(start: Int): List<Candidate> {
        val sign = state.operatorEnd(start, Operator.Subtract)?.takeIf { !tokens[it].spaceBefore }
        if (sign != null) return state.budget.nested { amountsAt(sign) }.map { state.negated(start, it) }
        val digits = withSuffix(start, Evidence.None) ?: numbersAt(start).firstOrNull()
        val others = literalsAt(start) + calls.callsAt(start) + groupsAt(start)
        return listOfNotNull(digits) +
            others.filter { it.value == null || it.value.type.kind == ValueType.Kind.Number }
    }

    private fun constantsAt(start: Int): List<Candidate> = listOfNotNull(state.words.constantAt(start)).map {
        val node = ConstantValue(it.value, tokens.span(start, it.end))
        // A letter can also be the first word of a phrase.
        val isPart = state.words.phrasesAt(start).any { phrase -> phrase.end > it.end }
        val evidence = if (isPart) Evidence.of(Likelihood.PartialConversion) else Evidence.None
        state.candidate(start, it.end, Outcome.Accepted(Operand(node, ValueType.Number)), evidence)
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

/** One of the [unit], whose name can begin with the number. */
private fun SearchState.oneOf(unit: ScopeMatch<WrittenUnit>, start: Int): Candidate? = unit.value?.let {
    val one = NumberLiteral(BigDecimal.ONE, written = null, tokens.span(start, unit.end))
    candidate(start, unit.end, context.algebra.quantity(Operand(one, ValueType.Number), it), unit.evidence)
}

/** One of a unit without a number next to a word or a sign that multiplies it, if the query has no other meaning. */
private fun SearchState.factorsAt(start: Int, units: UnitReader): List<Candidate> {
    val isSecond = start > 1 && (listOf(start - 1) + words.meanings.startsBefore(start)).distinct()
        .any { it > 0 && operatorEnd(it, Operator.Multiply) == start }
    if (!isSecond && start > 0) return emptyList()
    return units.unitsAt(start)
        .filter { isSecond || operatorEnd(it.end, Operator.Multiply) != null }
        .mapNotNull { oneOf(it, start) }
        .map { ScopeMatch(it.end, it.value, it.error, it.evidence + Evidence.lastResort()) }
}

private fun numberCandidate(end: Int, node: NumberLiteral, evidence: Evidence): Candidate =
    good(end, Operand(node, ValueType.Number), evidence)
