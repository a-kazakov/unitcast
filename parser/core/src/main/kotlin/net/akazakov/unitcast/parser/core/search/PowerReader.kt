package net.akazakov.unitcast.parser.core.search

import net.akazakov.unitcast.parser.core.Span
import net.akazakov.unitcast.parser.core.rule.Operand
import net.akazakov.unitcast.parser.core.rule.Outcome
import net.akazakov.unitcast.parser.core.rule.PostfixPart
import net.akazakov.unitcast.parser.core.rule.ScopeMatch
import net.akazakov.unitcast.parser.core.rule.ValueType
import net.akazakov.unitcast.parser.core.rule.WrittenUnit
import net.akazakov.unitcast.parser.core.rule.incompatible
import net.akazakov.unitcast.parser.core.token.Token
import net.akazakov.unitcast.parser.core.token.WordUse
import net.akazakov.unitcast.parser.core.tree.Factorial
import net.akazakov.unitcast.parser.core.tree.NumberLiteral
import net.akazakov.unitcast.parser.core.tree.Operator
import net.akazakov.unitcast.parser.core.tree.Quantity
import net.akazakov.unitcast.parser.core.tree.UnitExpression

/** Reads the tightest level: a primary with its exponent, its unit and the words that belong to it. */
internal class PowerReader(
    private val state: SearchState,
    private val units: UnitReader,
    private val primaries: PrimaryReader,
    private val postfixes: List<PostfixPart>,
) {
    private val tokens = state.tokens
    private val algebra = state.context.algebra
    private val unitless = HashMap<Int, List<Candidate>>()

    /** A unit attaches after the exponent, so `2^3 blips` is eight of them. */
    fun values(start: Int): List<Candidate> {
        val table = neighbourTable()
        for (base in powersAt(start)) {
            table.add(base)
            val operand = base.value
            if (operand != null && operand.type.kind == ValueType.Kind.Number && base.end < tokens.size) {
                quantities(start, base, operand).forEach(table::add)
                withPostfixes(start, base, operand).forEach(table::add)
            }
        }
        return table.toList()
    }

    /** The number with the unit after it, or divided by the unit after a slash. */
    private fun quantities(start: Int, base: Candidate, number: Operand): List<Candidate> {
        val divisors = if (tokens.isSymbol(base.end, "/")) units.divisorsAt(base.end + 1) else emptyList()
        return (units.unitsAt(base.end) + divisors).map { unit ->
            val value = unit.value
            val evidence = base.evidence + unit.evidence
            if (value == null) {
                broken(unit.end, checkNotNull(unit.error), evidence)
            } else {
                state.candidate(start, unit.end, algebra.quantity(number, value), evidence)
            }
        }
    }

    private fun withPostfixes(start: Int, base: Candidate, number: Operand): List<Candidate> =
        postfixes.mapNotNull { part ->
            state.words.roleAt(base.end, part.role)?.let { word ->
                part.apply(state.context, number, tokens.span(base.end, word.end))
                    ?.let { state.candidate(start, word.end, it, base.evidence) }
            }
        }

    /** Values with exponents but without a unit after them. */
    private fun powersAt(start: Int): List<Candidate> = unitless.getOrPut(start) {
        val table = operandTable()
        for (primary in primaries.primaries(start)) {
            val base = withFactorialsAndSquares(start, primary)
            val exponent = state.operatorEnd(base.end, Operator.Power).takeIf { base.error == null }
            if (exponent == null) {
                table.add(base)
            } else {
                exponentsAt(exponent)
                    .mapNotNull { state.combine(start, base, it, algebra::power) }
                    .forEach(table::add)
            }
        }
        table.toList()
    }

    /** An exponent may have a sign and an exponent of its own. */
    private fun exponentsAt(start: Int): List<Candidate> = state.budget.nested {
        val number = state.operatorEnd(start, Operator.Subtract)
        if (number == null) powersAt(start) else exponentsAt(number).map { state.negated(start, it) }
    }

    private fun withFactorialsAndSquares(start: Int, primary: Candidate): Candidate {
        var result = primary
        while (true) result = withOnePostfix(start, result) ?: return result
    }

    /** The value with the sign or the word directly after it, or `null` if there is none. */
    private fun withOnePostfix(start: Int, base: Candidate): Candidate? = base.value?.let { operand ->
        val token = tokens[base.end]
        val word = state.words.find<WordUse.PowerSuffix, Int>(base.end) { it.exponent }
        when {
            tokens.isSymbol(base.end, "!") -> base.end + 1 to factorial(operand, tokens.span(start, base.end + 1))
            token is Token.Superscript -> base.end + 1 to power(operand, base.end, base.end + 1, token.exponent)
            word != null -> word.end to power(operand, base.end, word.end, word.value)
            else -> null
        }
    }?.let { (end, outcome) -> state.candidate(start, end, outcome, base.evidence) }

    private fun factorial(operand: Operand, span: Span): Outcome = if (operand.type.kind == ValueType.Kind.Number) {
        Outcome.Accepted(Operand(Factorial(operand.node, span), ValueType.Number))
    } else {
        incompatible
    }

    private fun power(base: Operand, start: Int, end: Int, exponent: Int): Outcome {
        val node = NumberLiteral(exponent.toBigDecimal(), written = null, tokens.span(start, end))
        return algebra.power(base, Operand(node, ValueType.Number))
    }
}

/** Collects values; those with the same end and type are interchangeable for the rest of the query. */
internal fun operandTable(): CandidateTable<Operand> = CandidateTable({ it.type })

/** Collects values that a neighbour may still continue, for which the standard of a unit matters. */
internal fun neighbourTable(): CandidateTable<Operand> =
    CandidateTable({ it.type }, detail = { (it.node as? Quantity)?.unit?.standard })

/** What the size of a unit that no other one multiplies depends on. */
internal val UnitExpression.standard: String?
    get() = factors.first().unit.standard.takeIf { factors.drop(1).all { it.exponent < 0 } }
