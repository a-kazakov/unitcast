package net.akazakov.unitcast.parser.core.search

import net.akazakov.unitcast.parser.core.language.WordRole
import net.akazakov.unitcast.parser.core.rule.Algebra
import net.akazakov.unitcast.parser.core.rule.InfixPart
import net.akazakov.unitcast.parser.core.rule.Level
import net.akazakov.unitcast.parser.core.rule.LiteralScope
import net.akazakov.unitcast.parser.core.rule.Operand
import net.akazakov.unitcast.parser.core.rule.Outcome
import net.akazakov.unitcast.parser.core.rule.Trigger
import net.akazakov.unitcast.parser.core.rule.ValueType
import net.akazakov.unitcast.parser.core.rule.incompatible
import net.akazakov.unitcast.parser.core.rule.totalOfEach
import net.akazakov.unitcast.parser.core.token.QueryWords
import net.akazakov.unitcast.parser.core.token.Token
import net.akazakov.unitcast.parser.core.token.inUnit
import net.akazakov.unitcast.parser.core.tree.Operator
import net.akazakov.unitcast.parser.core.tree.isBelowOne
import net.akazakov.unitcast.parser.core.tree.isNumberPerUnit

/** A way to continue a value: what may follow, and what the two mean together. */
internal class Continuation(
    val rights: List<Candidate>,
    val isWhole: Boolean = false,
    val evidence: Evidence = Evidence.None,
    /** The token after a minus sign, and nothing for anything else. */
    val afterMinus: Int? = null,
    val combine: (Operand, Operand) -> Outcome?,
)

/** Finds the words and signs that continue a value, and the values behind them. */
internal class ContinuationReader(
    private val state: SearchState,
    private val units: UnitReader,
    private val source: ExpressionSource,
    private val parts: RuleParts,
    private val endings: Endings,
    private val scopeAt: (Int) -> LiteralScope,
) {
    private val tokens = state.tokens
    private val context = state.context

    /** What may follow a value of this [level] at the token [index]. */
    fun at(level: Level, index: Int): List<Continuation> =
        state.findings.continuations(level).getOrPut(index) { findAt(level, index) }

    private fun findAt(level: Level, index: Int): List<Continuation> {
        val signs = signsOf(level).mapNotNull { operator ->
            state.operatorEnd(index, operator)?.let { end ->
                val minus = end.takeIf { tokens.isSymbol(index, "-") }
                Continuation(source.expressions(level.tighter, end), afterMinus = minus) { left, right ->
                    apply(operator, left, right)
                }
            }
        }
        return signs + parts.infix[level].orEmpty().mapNotNull { part ->
            rightsOf(part, index)?.mapNotNull { it.closedBy(part) }?.let { rights ->
                val complete = if (part.isWhole) rights.filter { it.error == null } else rights
                val evidence = part.evidence + endings.evidenceOf(part.trigger, index)
                Continuation(complete, part.isWhole, evidence) { left, right -> combine(part, left, right) }
            }
        }
    }

    /** This right side with what the [part] needs behind it, or `null` if it does not stand there. */
    private fun Candidate.closedBy(part: InfixPart): Candidate? =
        part.endOf(scopeAt(end))?.let { if (it == end) this else Candidate(it, value, error, evidence) }

    /** The values on the right side of a [part], or `null` if its word does not stand at [index]. */
    private fun rightsOf(part: InfixPart, index: Int): List<Candidate>? {
        val rights = when (val trigger = part.trigger) {
            is Trigger.Word -> trigger.endAt(index)?.takeIf { part.isPossibleAt(scopeAt(index)) }
                ?.let { source.expressions(part.right, it) }

            is Trigger.Postposed ->
                trigger.sign.let { if (it == null) index else state.operatorEnd(index, it) }
                    ?.takeIf { state.words.hasRole(trigger.role) && startsNumber(it) }
                    ?.let { source.expressions(part.right, it) }
                    ?.mapNotNull { it.before(trigger.role, state.words) }

            // Two values without a word between them are only joined if both are complete.
            Trigger.Adjacent ->
                if (startsNumber(index)) source.expressions(part.right, index).filter { it.error == null } else null
        }
        return if (part.level == Level.Neighbour) rights?.filterNot { it.lacksUnit(rights) } else rights
    }

    /** The end of this word and of those after it, or `null` if they do not stand at [index]. */
    private fun Trigger.Word.endAt(index: Int): Int? =
        next.fold(state.words.roleAt(index, role)?.end) { end, role -> end?.let { state.words.roleAt(it, role)?.end } }

    /**
     * Whether this number is the beginning of a quantity among all [rights], so that it is not a plain one. A half
     * before the form for a conversion is none.
     */
    private fun Candidate.lacksUnit(rights: List<Candidate>): Boolean = value?.type?.kind == ValueType.Kind.Number &&
        !endings.converts(end) &&
        !(state.words.roleAt(end, inUnit) != null && value.node.isBelowOne()) &&
        rights.any { it.end > end && it.value?.type?.kind == ValueType.Kind.Quantity }

    private fun startsNumber(index: Int): Boolean = when (tokens[index]) {
        is Token.Number, is Token.VulgarFraction -> true
        is Token.Symbol -> tokens.isSymbol(index, "%") || units.unitsBeforeNumber(index).isNotEmpty()
        else -> state.words.numberWordAt(index) != null || units.unitsBeforeNumber(index).isNotEmpty()
    }

    private fun combine(part: InfixPart, left: Operand, right: Operand): Outcome? = when {
        !left.isForEach && !right.isForEach -> part.combine(context, left, right)
        part.makesTotal -> context.algebra.totalOfEach(left, right)
        else -> null
    }

    /** `a / 2 / unit` divides from left to right, so the number does not take the unit. */
    private fun apply(operator: Operator, left: Operand, right: Operand): Outcome? = when {
        left.isForEach || right.isForEach ->
            if (operator == Operator.Multiply) context.algebra.totalOfEach(left, right) else incompatible

        operator == Operator.Divide && !right.isGrouped && right.node.isNumberPerUnit -> null

        else -> parts.signs[operator].orEmpty().firstNotNullOfOrNull { it.combine(context, left, right) }
            ?: context.algebra.apply(operator, left, right)
    }
}

/** This value with a word for the [role] behind it, or `null` if there is no such word. */
private fun Candidate.before(role: WordRole, words: QueryWords): Candidate? =
    words.roleAt(end, role)?.let { Candidate(it.end, value, error, evidence) }

private val InfixPart.evidence: Evidence
    get() = if (isUnusual) Evidence.of(Likelihood.RateForAmount) else Evidence.None

private fun signsOf(level: Level): List<Operator> = when (level) {
    Level.Sum -> listOf(Operator.Add, Operator.Subtract)
    Level.Product -> listOf(Operator.Multiply, Operator.Divide)
    else -> emptyList()
}

private fun Algebra.apply(operator: Operator, left: Operand, right: Operand): Outcome = when (operator) {
    Operator.Add -> add(left, right)
    Operator.Subtract -> subtract(left, right)
    Operator.Multiply -> multiply(left, right)
    Operator.Divide -> divide(left, right)
    Operator.Power -> power(left, right)
}
