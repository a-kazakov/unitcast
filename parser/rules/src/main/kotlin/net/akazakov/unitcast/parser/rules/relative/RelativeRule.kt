package net.akazakov.unitcast.parser.rules.relative

import net.akazakov.unitcast.parser.core.Reason
import net.akazakov.unitcast.parser.core.Span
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
import net.akazakov.unitcast.parser.core.rule.WrittenUnit
import net.akazakov.unitcast.parser.core.tree.Operator
import java.math.BigDecimal

/**
 * Durations that are counted from a moment, roles `after`, `before`, `from`, `ago`, `ahead-before` and their
 * counterparts on the other side of the duration, `ago-before` and `ahead-after`.
 *
 * | Text | Result |
 * |---|---|
 * | `d after m`, `d from m` | m + d |
 * | `d before m` | m − d |
 * | `d ago`, `ago-before d` | now − d |
 * | `ahead-before d` at the beginning, `d ahead-after` | now + d |
 *
 * One unit without a number, as in `ahead-before unit`, is a duration too, unless the word also converts.
 *
 * d has to be a duration and m a day, a time of day or a moment; everything else is incompatible, but at the beginning
 * a word before d then keeps its other meanings. In the last two lines whole days and longer units are counted from the
 * current day and not from this minute, so the result is a day.
 */
public object RelativeRule : ContextRule {
    private val incompatible = Outcome.Rejected(Reason.IncompatibleUnits)
    private val conversion = WordRole("in")

    override val id: String = "relative"

    override val parts: List<RulePart> =
        listOf(
            phrase("after", Operator.Add),
            phrase("from", Operator.Add),
            phrase("before", Operator.Subtract),
            postfix("ago", Operator.Subtract),
            postfix("ahead-after", Operator.Add),
            prefix(WordRole("ahead-before"), Operator.Add),
            prefix(WordRole("ago-before"), Operator.Subtract),
            LiteralPart(emptySet()) { scope ->
                beforeWord(scope, WordRole("ago"), Operator.Subtract) +
                    beforeWord(scope, WordRole("ahead-after"), Operator.Add)
            },
        )

    private fun postfix(role: String, operator: Operator): RulePart =
        PostfixPart(WordRole(role), PostfixLevel.Neighbour) { context, operand, word ->
            shift(context, operand, context.moments.startOf(operand, word), operator)
        }

    private fun prefix(role: WordRole, operator: Operator): RulePart = LiteralPart(setOf(role)) { scope ->
        val word = scope.roleAt(scope.start, role)?.takeIf { scope.start == 0 }
        val span = scope.span(scope.start, word?.end ?: scope.start)
        val counted = word?.let { scope.expressionsAt(it.end) }.orEmpty().mapNotNull { match ->
            match.toLiteral { shift(scope.context, it, scope.context.moments.startOf(it, span), operator) }
        }
        val single = if (word == null || scope.roleAt(scope.start, conversion) != null) {
            emptyList()
        } else {
            scope.unitsAt(
                word.end,
            )
        }
        (counted + single.mapNotNull { unit -> unit.toLiteral { shiftByOne(scope, it, span, operator) } })
            .filter { it.outcome is Outcome.Accepted }
    }

    /** One unit without a number at the beginning, and then the word with the [role]. */
    private fun beforeWord(scope: LiteralScope, role: WordRole, operator: Operator): List<LiteralMatch> {
        if (scope.start > 0) return emptyList()
        return scope.unitsAt(0).mapNotNull { unit ->
            val word = scope.roleAt(unit.end, role)
            val shifted = word?.let {
                unit.toLiteral { shiftByOne(scope, it, scope.span(unit.end, word.end), operator) }
            }
            shifted?.outcome?.takeIf { it is Outcome.Accepted }?.let { LiteralMatch(word.end, it) }
        }
    }

    private fun shiftByOne(scope: LiteralScope, unit: WrittenUnit, word: Span, operator: Operator): Outcome {
        val context = scope.context
        return context.algebra.quantity(Operand.number(BigDecimal.ONE, word), unit)
            .then { shift(context, it, context.moments.startOf(it, word), operator) }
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
