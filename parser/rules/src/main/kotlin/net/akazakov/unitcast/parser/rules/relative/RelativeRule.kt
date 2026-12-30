package net.akazakov.unitcast.parser.rules.relative

import net.akazakov.unitcast.parser.core.Reason
import net.akazakov.unitcast.parser.core.language.WordRole
import net.akazakov.unitcast.parser.core.rule.ContextRule
import net.akazakov.unitcast.parser.core.rule.InfixPart
import net.akazakov.unitcast.parser.core.rule.Level
import net.akazakov.unitcast.parser.core.rule.Operand
import net.akazakov.unitcast.parser.core.rule.Outcome
import net.akazakov.unitcast.parser.core.rule.PostfixLevel
import net.akazakov.unitcast.parser.core.rule.PostfixPart
import net.akazakov.unitcast.parser.core.rule.RuleContext
import net.akazakov.unitcast.parser.core.rule.RulePart
import net.akazakov.unitcast.parser.core.rule.Trigger
import net.akazakov.unitcast.parser.core.rule.ValueType
import net.akazakov.unitcast.parser.core.tree.Moment
import net.akazakov.unitcast.parser.core.tree.Operator

/**
 * Durations that are counted from a moment, roles `after`, `before`, `from` and `ago`.
 *
 * | Text | Result |
 * |---|---|
 * | `d after m`, `d from m` | m + d |
 * | `d before m` | m − d |
 * | `d ago` | now − d |
 *
 * d has to be a duration and m a day, a time of day or a moment; everything else is incompatible.
 */
public object RelativeRule : ContextRule {
    private val incompatible = Outcome.Rejected(Reason.IncompatibleUnits)

    override val id: String = "relative"

    override val parts: List<RulePart> =
        listOf(
            phrase("after", Operator.Add),
            phrase("from", Operator.Add),
            phrase("before", Operator.Subtract),
            PostfixPart(WordRole("ago"), PostfixLevel.Neighbour) { context, operand, word ->
                val now = Moment(context.now.toLocalDateTime(), context.here, word)
                shift(context, operand, Operand(now, ValueType.Moment), Operator.Subtract)
            },
        )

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
