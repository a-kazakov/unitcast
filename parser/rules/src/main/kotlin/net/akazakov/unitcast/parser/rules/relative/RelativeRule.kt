package net.akazakov.unitcast.parser.rules.relative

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
import net.akazakov.unitcast.parser.core.rule.PostfixLevel
import net.akazakov.unitcast.parser.core.rule.PostfixPart
import net.akazakov.unitcast.parser.core.rule.RuleContext
import net.akazakov.unitcast.parser.core.rule.RulePart
import net.akazakov.unitcast.parser.core.rule.Trigger
import net.akazakov.unitcast.parser.core.tree.Operator

/**
 * Durations that are counted from a moment, roles `after`, `before`, `from`, `ago` and `in`.
 *
 * | Text | Result |
 * |---|---|
 * | `d after m`, `d from m` | m + d |
 * | `d before m` | m − d |
 * | `d ago` | now − d |
 * | `in d` at the beginning | now + d |
 *
 * d has to be a duration and m a day, a time of day or a moment; everything else is incompatible, but at the beginning
 * `in` then keeps its other meanings. In the last two lines whole days and longer units are counted from the current
 * day and not from this minute, so the result is a day.
 */
public object RelativeRule : ContextRule {
    private val incompatible = Outcome.Rejected(Reason.IncompatibleUnits)
    private val within = WordRole("in")

    override val id: String = "relative"

    override val parts: List<RulePart> =
        listOf(
            phrase("after", Operator.Add),
            phrase("from", Operator.Add),
            phrase("before", Operator.Subtract),
            PostfixPart(WordRole("ago"), PostfixLevel.Neighbour) { context, operand, word ->
                shift(context, operand, context.moments.startOf(operand, word), Operator.Subtract)
            },
            LiteralPart(setOf(within), ::readAhead),
        )

    private fun readAhead(scope: LiteralScope): List<LiteralMatch> {
        val word = scope.roleAt(scope.start, within)?.takeIf { scope.start == 0 } ?: return emptyList()
        val span = scope.span(scope.start, word.end)
        return scope.expressionsAt(word.end).mapNotNull { match ->
            match.toLiteral { shift(scope.context, it, scope.context.moments.startOf(it, span), Operator.Add) }
        }.filter { it.outcome is Outcome.Accepted }
    }

    private fun phrase(role: String, operator: Operator): RulePart =
        InfixPart(Trigger.Word(WordRole(role)), Level.Sum, right = Level.Product) { context, left, right ->
            shift(context, left, right, operator)
        }

    private fun shift(context: RuleContext, duration: Operand, moment: Operand, operator: Operator): Outcome = when {
        !context.moments.isDuration(duration) || !moment.type.isMoment -> incompatible
        operator == Operator.Add -> context.algebra.add(moment, duration)
        else -> context.algebra.subtract(moment, duration)
    }
}
