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
import net.akazakov.unitcast.parser.core.rule.fromNow
import net.akazakov.unitcast.parser.core.token.Token
import net.akazakov.unitcast.parser.core.tree.Binary
import net.akazakov.unitcast.parser.core.tree.Convert
import net.akazakov.unitcast.parser.core.tree.Operator
import java.math.BigDecimal

/**
 * Durations that are counted from a moment, roles `after`, `before`, `from`, `from-after`, `ago`, `ahead-before` and
 * their counterparts on the other side of the duration, `ago-before` and `ahead-after`.
 *
 * | Text | Result |
 * |---|---|
 * | `d after m`, `d from m` | m + d |
 * | `d before m` | m − d |
 * | `m from-after d`, `from m d`, both also with `ahead-after` at the end | m + d |
 * | the same with `ago` at the end | m − d |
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
    private val from = WordRole("from")
    private val fromAfter = WordRole("from-after")

    override val id: String = "relative"

    override val parts: List<RulePart> =
        listOf(
            phrase("after", Operator.Add),
            phrase(from.id, Operator.Add),
            phrase("before", Operator.Subtract),
            InfixPart(Trigger.Word(fromAfter), Level.Conversion, right = Level.Sum) { context, left, right ->
                if (left.type.isMoment) shiftFrom(context, left, right) else null
            },
            postfix("ago", Operator.Subtract),
            postfix("ahead-after", Operator.Add),
            LiteralPart(setOf(from), ::readFrom),
            prefix(WordRole("ahead-before"), Operator.Add),
            prefix(WordRole("ago-before"), Operator.Subtract),
            LiteralPart(emptySet()) { scope ->
                beforeWord(scope, WordRole("ago"), Operator.Subtract) +
                    beforeWord(scope, WordRole("ahead-after"), Operator.Add)
            },
        )

    private fun postfix(role: String, operator: Operator): RulePart =
        PostfixPart(WordRole(role), PostfixLevel.Neighbour) { context, operand, word ->
            // The answer to a question asking for a number of units is not a distance.
            if (operand.node is Convert) {
                null
            } else {
                shift(context, operand, context.moments.startOf(operand, word), operator)
            }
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

    /** The word, a moment and a duration. */
    private fun readFrom(scope: LiteralScope): List<LiteralMatch> {
        val word = scope.roleAt(scope.start, from)?.takeIf { scope.start == 0 } ?: return emptyList()
        return scope.expressionsAt(word.end).filter { scope.token(it.end) is Token.Number }.flatMap { moment ->
            scope.expressionsAt(moment.end).mapNotNull { distance ->
                moment.toLiteral(distance) { start, value ->
                    if (start.type.isMoment) shiftFrom(scope.context, start, value) else null
                }
            }
        }.filter { it.outcome is Outcome.Accepted }
    }

    /** The [distance] is a duration, or one that the word after it counts from now. */
    private fun shiftFrom(context: RuleContext, moment: Operand, distance: Operand): Outcome? {
        val fromNow = distance.fromNow(context.moments)
        return when {
            fromNow != null -> shift(context, fromNow.duration, moment, fromNow.operator)

            // After an hour, another number of hours is more likely the end of the time.
            distance.node is Binary || context.moments.isBareTime(moment) -> null

            else -> shift(context, distance, moment, Operator.Add)
        }
    }

    private fun shift(context: RuleContext, duration: Operand, moment: Operand, operator: Operator): Outcome = when {
        !context.moments.isDuration(duration) || !moment.type.isMoment -> incompatible
        operator == Operator.Add -> context.algebra.add(moment, duration)
        else -> context.algebra.subtract(moment, duration)
    }
}
