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
import net.akazakov.unitcast.parser.core.token.constantAt
import net.akazakov.unitcast.parser.core.token.inUnit
import net.akazakov.unitcast.parser.core.tree.Binary
import net.akazakov.unitcast.parser.core.tree.Call
import net.akazakov.unitcast.parser.core.tree.ConstantValue
import net.akazakov.unitcast.parser.core.tree.Factorial
import net.akazakov.unitcast.parser.core.tree.Node
import net.akazakov.unitcast.parser.core.tree.NumberLiteral
import net.akazakov.unitcast.parser.core.tree.Operator
import net.akazakov.unitcast.parser.core.tree.Quantity
import net.akazakov.unitcast.parser.core.tree.Signature
import net.akazakov.unitcast.parser.core.tree.UnitExpression
import net.akazakov.unitcast.parser.core.tree.foldedOrNull
import net.akazakov.unitcast.parser.core.tree.isBelowOne

/** Reads the tightest level: a primary with its exponent, its unit and the words that belong to it. */
internal class PowerReader(
    private val state: SearchState,
    private val units: UnitReader,
    private val primaries: PrimaryReader,
    private val calls: CallReader,
    private val postfixes: List<PostfixPart>,
) {
    private val tokens = state.tokens
    private val algebra = state.context.algebra

    /** A unit attaches after the exponent, so `2^3 blips` is eight of them. */
    fun values(start: Int): List<Candidate> {
        val table = neighbourTable()
        for (base in powersAt(start).flatMap { withFactors(start, it) }) {
            table.add(base)
            val operand = base.value
            if (operand != null && base.end < tokens.size) {
                val isNumber = operand.type.kind == ValueType.Kind.Number
                val isAngle = operand.type.isAngle && operand.node is Call
                if (isNumber || isAngle) quantities(start, base, operand).forEach(table::add)
                if (isNumber) withPostfixes(start, base, operand).forEach(table::add)
            }
        }
        return table.toList()
    }

    /**
     * Whether a constant or a function starts at [index], so a number before it multiplies it. The name of a
     * function without parentheses that is also a unit is the unit there.
     */
    fun isFactorAt(index: Int): Boolean {
        val isFunction = state.words.functions.prefixAt(index) != null && units.unitsAt(index).isEmpty()
        return state.words.functions.callAt(index) != null || state.words.constantAt(index) != null || isFunction
    }

    /** The number or constant [left], also multiplied by the constants and functions directly after it. */
    private fun withFactors(start: Int, left: Candidate): List<Candidate> {
        val operand = left.value
        val isCoefficient = operand != null && !operand.isGrouped &&
            (operand.node.lastFactor.isSymbolic || operand.node.foldedOrNull(MAX_COEFFICIENT_DIGITS) != null)
        if (!isCoefficient || !isFactorAt(left.end)) return listOf(left)
        val factors = state.budget.nested { powersAt(left.end) + calls.prefixCallsAt(left.end) }
        return listOf(left) + factors.mapNotNull { state.combine(start, left, it, algebra::multiply) }
            .flatMap { withFactors(start, it) }
    }

    /**
     * A product with a constant or a root needs no sign: `√2π`, `π²√2`. After `^2` it is unclear where the exponent
     * ends.
     */
    private val Node.isSymbolic: Boolean
        get() {
            val hasRaisedExponent = this is Binary && operator == Operator.Power && right.isUnwritten
            val base = if (this is Binary && hasRaisedExponent) left else this
            val signature = (this as? Call)?.function?.signature
            return base is ConstantValue || signature is Signature.Root || signature == Signature.AnyRoot
        }

    private val Node.isUnwritten: Boolean get() = this is NumberLiteral && written == null

    private val Node.lastFactor: Node get() = if (this is Binary && operator == Operator.Multiply) right else this

    /**
     * The number with the unit after it, or divided by the unit after a slash. A half more likely takes the unit before
     * it if
     * the form of the next one says that something is converted to it.
     */
    private fun quantities(start: Int, base: Candidate, number: Operand): List<Candidate> {
        val divisors = if (tokens.isSymbol(base.end, "/")) units.divisorsAt(base.end + 1) else emptyList()
        val isTarget = state.words.roleAt(base.end, inUnit) != null && number.node.isBelowOne()
        val form = if (isTarget) Evidence.of(Likelihood.SecondReading) else Evidence.None
        return (units.unitsAt(base.end) + divisors).map { unit ->
            val value = unit.value
            val evidence = base.evidence + unit.evidence + form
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
    private fun powersAt(start: Int): List<Candidate> = state.findings.unitless.getOrPut(start) {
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

    /** An exponent may have a sign and an exponent of its own, or be a function without parentheses. */
    private fun exponentsAt(start: Int): List<Candidate> = state.budget.nested {
        val number = state.operatorEnd(start, Operator.Subtract)
        if (number == null) {
            powersAt(start) + calls.prefixCallsAt(start)
        } else {
            exponentsAt(number).map { state.negated(start, it) }
        }
    }

    private fun withFactorialsAndSquares(start: Int, primary: Candidate): Candidate {
        var result = primary
        while (true) result = withOnePostfix(start, result) ?: return result
    }

    /** The value with the sign or the word directly after it, or `null` if there is none. */
    private fun withOnePostfix(start: Int, base: Candidate): Candidate? = base.value?.let { operand ->
        val token = tokens[base.end]
        // A unit or a word that can precede one takes priority over an exponent here.
        val prefix = state.words.find<WordUse.PowerPrefix, Int>(base.end) { it.exponent }
        val word = state.words.find<WordUse.PowerSuffix, Int>(base.end) { it.exponent }
            .takeIf { prefix == null || listOf(base.end, prefix.end).all { units.unitsAt(it).isEmpty() } }
        val function = state.words.functions.suffixAt(base.end)
        when {
            tokens.isSymbol(base.end, "!") -> {
                // Several signs are one operator, with factors that far apart.
                val end = (base.end..tokens.size).first { !tokens.isSymbol(it, "!") }
                end to factorial(operand, tokens.span(start, end), step = end - base.end)
            }

            token is Token.Superscript -> base.end + 1 to power(operand, base.end, base.end + 1, token.exponent)

            word != null -> word.end to power(operand, base.end, word.end, word.value)

            function != null -> {
                val span = tokens.span(start, function.end)
                function.end to state.context.functions.call(function, listOf(operand), span)
            }

            else -> null
        }
    }?.let { (end, outcome) -> state.candidate(start, end, outcome, base.evidence) }

    private fun factorial(operand: Operand, span: Span, step: Int): Outcome =
        if (operand.type.kind == ValueType.Kind.Number) {
            Outcome.Accepted(Operand(Factorial(operand.node, span, step), ValueType.Number))
        } else {
            incompatible
        }

    private fun power(base: Operand, start: Int, end: Int, exponent: Int): Outcome {
        val node = NumberLiteral(exponent.toBigDecimal(), written = null, tokens.span(start, end))
        return algebra.power(base, Operand(node, ValueType.Number))
    }
}

/** Longer numbers are not worth reading twice. */
private const val MAX_COEFFICIENT_DIGITS = 1000

/** Collects values; those with the same end and type are interchangeable for the rest of the query. */
internal fun operandTable(): CandidateTable<Operand> = CandidateTable({ it.type })

/** Collects values that a neighbour may still continue, for which the standard of a unit matters. */
internal fun neighbourTable(): CandidateTable<Operand> =
    CandidateTable({ it.type }, detail = { (it.node as? Quantity)?.unit?.standard })

/** What the size of a unit that no other one multiplies depends on. */
internal val UnitExpression.standard: String?
    get() = factors.first().unit.standard.takeIf { factors.drop(1).all { it.exponent < 0 } }
