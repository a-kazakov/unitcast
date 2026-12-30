package net.akazakov.unitcast.parser.rules.interval

import net.akazakov.unitcast.parser.core.Reason
import net.akazakov.unitcast.parser.core.language.WordRole
import net.akazakov.unitcast.parser.core.rule.ContextRule
import net.akazakov.unitcast.parser.core.rule.InfixPart
import net.akazakov.unitcast.parser.core.rule.Level
import net.akazakov.unitcast.parser.core.rule.LiteralMatch
import net.akazakov.unitcast.parser.core.rule.LiteralPart
import net.akazakov.unitcast.parser.core.rule.LiteralScope
import net.akazakov.unitcast.parser.core.rule.Operand
import net.akazakov.unitcast.parser.core.rule.Outcome
import net.akazakov.unitcast.parser.core.rule.RulePart
import net.akazakov.unitcast.parser.core.rule.SignPart
import net.akazakov.unitcast.parser.core.rule.Trigger
import net.akazakov.unitcast.parser.core.token.Token
import net.akazakov.unitcast.parser.core.tree.Operator
import net.akazakov.unitcast.parser.core.tree.TimeOfDay

/**
 * The time between two moments, roles `from`, `to`, `until`, `between` and `and`.
 *
 * | Text | Result |
 * |---|---|
 * | `a to b`, `a until b` | b − a |
 * | `from a to b`, `from a until b` | b − a |
 * | `between a and b` | b − a |
 * | `a - b`, two times of day without a zone, a before b | b − a |
 *
 * If both are times of day without a zone and b is before a, b is on the next day. Two equal times are no
 * time apart. Anything but moments, days and times of day is incompatible.
 */
public object IntervalRule : ContextRule {
    private val from = WordRole("from")
    private val to = WordRole("to")
    private val until = WordRole("until")
    private val between = WordRole("between")
    private val and = WordRole("and")

    override val id: String = "interval"

    override val parts: List<RulePart> =
        listOf(
            infix(to),
            infix(until),
            SignPart(Operator.Subtract) { context, left, right ->
                context.moments.takeIf { it.isBareTime(left) && it.isBareTime(right) && left.isBefore(right) }
                    ?.interval(left, right)
            },
            LiteralPart(setOf(from, to, until)) { scope -> readPhrase(scope, from, listOf(to, until)) },
            LiteralPart(setOf(between, and)) { scope -> readPhrase(scope, between, listOf(and)) },
        )

    private fun infix(role: WordRole): RulePart =
        InfixPart(Trigger.Word(role), Level.Conversion, right = Level.Sum) { context, left, right ->
            context.moments.interval(left, right)
        }

    private fun Operand.isBefore(other: Operand): Boolean = (node as TimeOfDay).time < (other.node as TimeOfDay).time

    /** A phrase that [opens] with one word and has one of the [middles] between its two moments. */
    private fun readPhrase(scope: LiteralScope, opens: WordRole, middles: List<WordRole>): List<LiteralMatch> {
        val first = scope.roleAt(scope.start, opens) ?: return emptyList()
        return scope.expressionsAt(first.end).flatMap { start ->
            if (scope.token(start.end) is Token.End) {
                listOf(LiteralMatch(start.end, Outcome.Rejected(Reason.Incomplete)))
            } else {
                middles.mapNotNull { scope.roleAt(start.end, it) }
                    .flatMap { scope.expressionsAt(it.end) }
                    .mapNotNull { end -> start.toLiteral(end, scope.context.moments::interval) }
            }
        }
    }
}
