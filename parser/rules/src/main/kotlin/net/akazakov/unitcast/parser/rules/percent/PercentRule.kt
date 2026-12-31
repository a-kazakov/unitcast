package net.akazakov.unitcast.parser.rules.percent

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
import net.akazakov.unitcast.parser.core.rule.SignPart
import net.akazakov.unitcast.parser.core.rule.TargetMatch
import net.akazakov.unitcast.parser.core.rule.TargetPart
import net.akazakov.unitcast.parser.core.rule.Trigger
import net.akazakov.unitcast.parser.core.rule.ValueType
import net.akazakov.unitcast.parser.core.tree.Binary
import net.akazakov.unitcast.parser.core.tree.Negate
import net.akazakov.unitcast.parser.core.tree.NumberLiteral
import net.akazakov.unitcast.parser.core.tree.Operator
import net.akazakov.unitcast.parser.core.tree.Percent
import net.akazakov.unitcast.parser.core.tree.Target
import net.akazakov.unitcast.parser.core.tree.isBelowOne
import java.math.BigDecimal

/**
 * Percentages, roles `percent`, `percent-before`, `percent-of`, `of`, `of-after`, `of-reversed`, `off`,
 * `percent-off`, `off-after`, `off-before` and `on`.
 *
 * | Text | Result |
 * |---|---|
 * | `p %` after a number without a unit, `percent-before p` | a percentage |
 * | a conversion to `%` | a percentage; only for values without a dimension |
 * | `p % of x`, `n of x` | p % × x, n × x; nothing else can stand before `of` |
 * | `p % x of-after` | p % × x |
 * | `x p percent-of` | p % × x |
 * | `x of-reversed p %` | p % × x; nothing else can stand after `of-reversed` |
 * | `x of-reversed -p %` | x − p % × x |
 * | `p % off x` | x − p % × x |
 * | `p % percent-off x` | the same, but nothing else can stand before this word |
 * | `p % off-after`, `off-before p %` | the percentage that is left, 100 % − p % |
 * | `x p % off-after`, `x p % off`, `x off-before p %` | x − p % × x |
 * | `y off x` for equal dimensions | x − y |
 * | `n off x` for a number n below one | x − n × x |
 * | `p % on x` | x + p % × x; nothing but a percentage can stand before `on` |
 * | `x + p %`, `x - p %` | x ± p % × x, unless x is a percentage itself or a moment |
 * | `x - p % off-after`, `x - p % off` | x − p % × x |
 *
 * `of`, `off` and `on` bind to the next value only. Moments are incompatible.
 */
public object PercentRule : ContextRule {
    private val percent = WordRole("percent")
    private val percentBefore = WordRole("percent-before")
    private val ofReversed = WordRole("of-reversed")
    private val of = WordRole("of")
    private val ofAfter = WordRole("of-after")
    private val percentOf = WordRole("percent-of")
    private val off = WordRole("off")
    private val percentOff = WordRole("percent-off")
    private val offAfter = WordRole("off-after")
    private val offBefore = WordRole("off-before")
    private val on = WordRole("on")

    override val id: String = "percent"

    override val parts: List<RulePart> =
        listOf(
            PostfixPart(percent, PostfixLevel.Number) { _, operand, word ->
                val node = Percent(operand.node, operand.node.span.union(word))
                Outcome.Accepted(Operand(node, ValueType.Percent))
            },
            TargetPart(setOf(percent), needsWord = true) { scope ->
                listOfNotNull(scope.roleAt(scope.start, percent)).map { TargetMatch.Found(it.end, Target.Percent) }
            },
            LiteralPart(setOf(percentBefore), ::readBefore),
            InfixPart(Trigger.Word(ofReversed), Level.Phrase, right = Level.Phrase) { context, left, right ->
                val minus = (right.node as? Negate)?.let { Operand(it.operand, right.type) }
                when {
                    !right.isPercent() -> null
                    minus != null -> takeOff(context, minus, left)
                    else -> partOf(context, right, left)
                }
            },
            phrase(of) { context, left, right ->
                if (left.type.isPlain) partOf(context, left, right) else incompatible
            },
            InfixPart(Trigger.Postposed(ofAfter), Level.Phrase, right = Level.Neighbour) { context, left, right ->
                if (left.type.isPlain) partOf(context, left, right) else null
            },
            InfixPart(Trigger.Postposed(percentOf), Level.Phrase, right = Level.Neighbour) { context, left, part ->
                val percentage = Operand(Percent(part.node, part.node.span), ValueType.Percent)
                if (part.node is NumberLiteral) partOf(context, percentage, left) else null
            },
            phrase(off) { context, left, right -> takeOff(context, left, right) },
            phrase(percentOff) { context, left, right ->
                if (left.isPercent()) takeOff(context, left, right) else null
            },
            behind(Trigger.Postposed(off), Level.Phrase),
            behind(Trigger.Postposed(off, Operator.Subtract), Level.Sum),
            PostfixPart(offAfter, PostfixLevel.Neighbour) { context, operand, word ->
                context.rest(operand, word)
            },
            LiteralPart(setOf(offBefore), ::readLeft),
            InfixPart(Trigger.Adjacent, Level.Phrase, right = Level.Neighbour) { context, left, right ->
                if (right.discount() != null && !left.isPercent()) takeOff(context, right, left) else null
            },
            behind(Trigger.Word(offBefore), Level.Phrase),
            phrase(on) { context, left, right ->
                val isPart = left.isPercent() && !right.isPercent()
                if (isPart) context.algebra.change(right, left, Operator.Add) else incompatible
            },
            sign(Operator.Add),
            sign(Operator.Subtract),
        )

    private fun readBefore(scope: LiteralScope): List<LiteralMatch> {
        val word = scope.roleAt(scope.start, percentBefore) ?: return emptyList()
        return scope.expressionsAt(word.end).mapNotNull { match ->
            match.toLiteral { number ->
                val node = Percent(number.node, scope.span(scope.start, match.end))
                val percentage = Outcome.Accepted(Operand(node, ValueType.Percent))
                percentage.takeIf { number.node is NumberLiteral && number.type.isPlain }
            }
        }
    }

    /** What is left after the percentage behind the word. */
    private fun readLeft(scope: LiteralScope): List<LiteralMatch> {
        val word = scope.roleAt(scope.start, offBefore) ?: return emptyList()
        val span = scope.span(scope.start, word.end)
        return scope.expressionsAt(word.end).mapNotNull { match ->
            match.toLiteral { scope.context.rest(it, span) }
        }
    }

    /** A hundred percent without those that are [taken], or `null` if it is no percentage; the [word] says so. */
    private fun RuleContext.rest(taken: Operand, word: Span): Outcome? = (taken.node as? Percent)?.let { percent ->
        val magnitude = Operand(percent.magnitude, ValueType.Number, isGrouped = true)
        algebra.subtract(Operand.number(hundred, word), magnitude)
            .then { Outcome.Accepted(Operand(Percent(it.node, percent.span.union(word), percent), ValueType.Percent)) }
    }

    private val incompatible = Outcome.Rejected(Reason.IncompatibleUnits)
    private val hundred = BigDecimal(100)

    private fun partOf(context: RuleContext, amount: Operand, base: Operand): Outcome =
        if (amount.discount() == null) context.algebra.multiply(amount, base) else takeOff(context, amount, base)

    /** A number below one is a part of the base: a half off eight. */
    private fun takeOff(context: RuleContext, amount: Operand, base: Operand): Outcome {
        val isPart = amount.type.kind == ValueType.Kind.Number && amount.node.isBelowOne()
        val part = if (isPart) context.algebra.multiply(amount, base) else Outcome.Accepted(amount.discount() ?: amount)
        return part.then { context.algebra.change(base, it, Operator.Subtract) }
    }

    private fun phrase(role: WordRole, combine: (RuleContext, Operand, Operand) -> Outcome?): RulePart =
        InfixPart(Trigger.Word(role), Level.Phrase, right = Level.Phrase, combine = combine)

    /** A discount behind the price. */
    private fun behind(trigger: Trigger, level: Level): RulePart =
        InfixPart(trigger, level, right = Level.Neighbour) { context, left, right ->
            if (right.isPercent() && !left.isPercent()) takeOff(context, right, left) else null
        }

    /** A percentage after a sign is a part of the value before it. */
    private fun sign(operator: Operator): RulePart = SignPart(operator) { context, left, right ->
        val isChange = right.isPercent() && !left.isPercent() && !left.type.isMoment
        when {
            !isChange -> null

            // The minus says the same as the word for the discount.
            operator == Operator.Subtract -> takeOff(context, right, left)

            else -> context.algebra.change(left, right, operator)
        }
    }

    /** The percentage without which this one is the [rest], or `null`. */
    private fun Operand.discount(): Operand? = (node as? Percent)?.discount?.let { Operand(it, ValueType.Percent) }

    private fun Operand.isPercent(): Boolean = type.kind == ValueType.Kind.Percent
}
