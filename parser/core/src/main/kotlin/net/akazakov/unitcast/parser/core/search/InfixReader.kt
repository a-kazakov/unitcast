package net.akazakov.unitcast.parser.core.search

import net.akazakov.unitcast.parser.core.rule.Algebra
import net.akazakov.unitcast.parser.core.rule.InfixPart
import net.akazakov.unitcast.parser.core.rule.Level
import net.akazakov.unitcast.parser.core.rule.Operand
import net.akazakov.unitcast.parser.core.rule.Outcome
import net.akazakov.unitcast.parser.core.rule.PostfixLevel
import net.akazakov.unitcast.parser.core.rule.Trigger
import net.akazakov.unitcast.parser.core.token.Token
import net.akazakov.unitcast.parser.core.tree.Operator
import net.akazakov.unitcast.parser.core.tree.isNumberPerUnit

/** Reads chains of values that words, signs or nothing at all join on one level. */
internal class InfixReader(
    private val state: SearchState,
    private val units: UnitReader,
    private val conversions: ConversionReader,
    private val source: ExpressionSource,
    private val parts: RuleParts,
) {
    private val tokens = state.tokens
    private val context = state.context

    /** A way to continue a value: what may follow, and what the two mean together. */
    private class Continuation(val rights: List<Candidate>, val combine: (Operand, Operand) -> Outcome?)

    fun chains(level: Level, start: Int): List<Candidate> {
        val table = operandTable()
        source.expressions(level.tighter, start).forEach(table::add)
        table.forEachByEnd { left ->
            if (left.end < tokens.size) extend(level, start, left).forEach(table::add)
        }
        return table.toList()
    }

    private fun extend(level: Level, start: Int, left: Candidate): List<Candidate> {
        val special = when (level) {
            Level.Neighbour -> withPostfixes(start, left)
            Level.Conversion -> conversions.convert(start, left)
            Level.Product -> dividedByUnits(start, left)
            else -> emptyList()
        }
        return special + continuations(level, left.end).flatMap { next ->
            next.rights.mapNotNull { right ->
                state.budget.step()
                state.combine(start, left, right, next.combine)
            }
        }
    }

    /** The whole value on the left for each one of the units after a slash. */
    private fun dividedByUnits(start: Int, left: Candidate): List<Candidate> =
        units.divisorsAfter(left.end).mapNotNull { unit ->
            state.budget.step()
            val value = left.value
            val divisor = unit.value
            val evidence = left.evidence + unit.evidence
            if (value == null || divisor == null) {
                broken(unit.end, checkNotNull(worstOf(left, unit)), evidence)
            } else {
                state.candidate(start, unit.end, context.algebra.perUnit(value, divisor.expression), evidence)
            }
        }

    private fun continuations(level: Level, index: Int): List<Continuation> {
        val signs = signsOf(level).mapNotNull { operator ->
            state.operatorEnd(index, operator)?.let { end ->
                Continuation(source.expressions(level.tighter, end)) { left, right -> apply(operator, left, right) }
            }
        }
        return signs + parts.infix[level].orEmpty().mapNotNull { part ->
            rightsOf(part, index)?.let { rights ->
                Continuation(rights) { left, right -> part.combine(context, left, right) }
            }
        }
    }

    /** The values on the right side of a [part], or `null` if its word does not stand at [index]. */
    private fun rightsOf(part: InfixPart, index: Int): List<Candidate>? = when (val trigger = part.trigger) {
        is Trigger.Word -> state.words.roleAt(index, trigger.role)?.let { source.expressions(part.right, it.end) }

        // Two values without a word between them are only joined if both are complete.
        Trigger.Adjacent -> if (startsNumber(index)) {
            source.expressions(part.right, index).filter { it.error == null }
        } else {
            null
        }
    }

    private fun startsNumber(index: Int): Boolean = when (tokens[index]) {
        is Token.Number, is Token.VulgarFraction -> true
        else -> state.words.numberWordAt(index) != null || units.unitsBeforeNumber(index).isNotEmpty()
    }

    /** `a / 2 / unit` divides from left to right, so the number does not take the unit. */
    private fun apply(operator: Operator, left: Operand, right: Operand): Outcome? = when {
        operator == Operator.Divide && !right.isGrouped && right.node.isNumberPerUnit -> null

        else -> parts.signs[operator].orEmpty().firstNotNullOfOrNull { it.combine(context, left, right) }
            ?: context.algebra.apply(operator, left, right)
    }

    /** Words after a chain of quantities. */
    private fun withPostfixes(start: Int, left: Candidate): List<Candidate> =
        parts.postfix[PostfixLevel.Neighbour].orEmpty().mapNotNull { part ->
            state.words.roleAt(left.end, part.role)?.let { word ->
                val error = left.error
                if (error != null) {
                    broken(word.end, error, left.evidence)
                } else {
                    part.apply(context, checkNotNull(left.value), tokens.span(left.end, word.end))
                        ?.let { state.candidate(start, word.end, it, left.evidence) }
                }
            }
        }
}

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

/** The next level that binds more tightly. */
internal val Level.tighter: Level get() = Level.entries[ordinal + 1]
