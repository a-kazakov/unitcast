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
import java.math.BigDecimal

/**
 * Percentages, roles `percent`, `percent-before`, `percent-of`, `of`, `of-after`, `of-reversed`, `off`,
 * `percent-off`, `off-after`, `off-before`, `tenths-left` and `on`.
 *
 * | Text | Result |
 * |---|---|
 * | `p %` after a number without a unit, `percent-before p` | a percentage |
 * | a conversion to `%` | a percentage; only for values without a dimension |
 * | `p % of x`, `n of x` | p % × x, n × x; nothing else can stand before `of` |
 * | `p % x of-after` | p % × x |
 * | `x p percent-of` | p % × x |
 * | `x of-reversed p %` | p % × x; nothing else but a number below one can stand after `of-reversed` |
 * | `x of-reversed n` for a number n below one | n × x |
 * | `x of-reversed -p %` | x − p % × x |
 * | `p % off x` | x − p % × x |
 * | `p % percent-off x` | the same, but nothing else can stand before this word |
 * | `p % off-after`, `off-before p %` | the percentage that is left, 100 % − p % |
 * | `x p % off-after`, `x p % off`, `x off-before p %` | x − p % × x |
 * | `p % off-after x`, `off-before p % x`, also with `in`, `to`, `at`, `for`, `from` or `per` between | x − p % × x |
 * | `x p % off-after`, also with `for-after`, `from-after` or `per-after` between | x − p % × x |
 * | `n tenths-left` | the percentage that is left: 80 % for `8`, 75 % for `7.5` and `75` |
 * | `x off p %` | x − p % × x |
 * | `y off x` for equal dimensions | x − y |
 * | `n off x` for a number n below one | x − n × x |
 * | `p % on x` | x + p % × x; nothing but a percentage can stand before `on`, and a discount is taken off |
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
    private val tenthsLeft = WordRole("tenths-left")
    private val on = WordRole("on")

    /** Words with other meanings that also stand between a discount and what it is taken off. */
    private val between =
        listOf("in", "to", "at", "for", "for-after", "from", "from-after", "per", "per-after").map(::WordRole)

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
                    right.isPart() -> context.algebra.multiply(right, left)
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
            phrase(off) { context, left, right ->
                val isPriceFirst = right.isPercent() && !left.isPercent() && !left.isPart()
                if (isPriceFirst) takeOff(context, right, left) else takeOff(context, left, right)
            },
            phrase(percentOff) { context, left, right ->
                if (left.isPercent()) takeOff(context, left, right) else null
            },
            behind(Trigger.Postposed(off), Level.Phrase),
            behind(Trigger.Postposed(off, Operator.Subtract), Level.Sum),
            PostfixPart(offAfter, PostfixLevel.Neighbour) { context, operand, word ->
                context.rest(operand, word)
            },
            LiteralPart(setOf(offBefore), ::readLeft),
            PostfixPart(tenthsLeft, PostfixLevel.Number) { context, operand, word ->
                percentLeft(operand)?.let { context.rest(it, word) }
            },
            discounted(Trigger.Adjacent),
            behind(Trigger.Word(offBefore), Level.Phrase),
            phrase(on) { context, left, right ->
                when {
                    !left.isPercent() || right.isPercent() -> incompatible
                    left.discount() != null -> takeOff(context, left, right)
                    else -> context.algebra.change(right, left, Operator.Add)
                }
            },
            sign(Operator.Add),
            sign(Operator.Subtract),
        ) + between.map { discounted(Trigger.Word(it)) }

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

    /** What a discount to this [number] of tenths takes away. From ten on, its two digits are hundredths. */
    private fun percentLeft(number: Operand): Operand? {
        val value = (number.node as? NumberLiteral)?.value?.takeIf { it.signum() > 0 && it < hundred } ?: return null
        val left = if (value < BigDecimal.TEN) value.movePointRight(1) else value
        val span = number.node.span
        return Operand(Percent(Operand.number(hundred - left, span).node, span), ValueType.Percent)
    }

    private val incompatible = Outcome.Rejected(Reason.IncompatibleUnits)
    private val hundred = BigDecimal(100)

    private fun partOf(context: RuleContext, amount: Operand, base: Operand): Outcome =
        if (amount.discount() == null) context.algebra.multiply(amount, base) else takeOff(context, amount, base)

    /** A number below one is a part of the base: a half off eight. */
    private fun takeOff(context: RuleContext, amount: Operand, base: Operand): Outcome {
        val percentage = amount.discount() ?: amount
        val part = if (amount.isPart()) context.algebra.multiply(amount, base) else Outcome.Accepted(percentage)
        return part.then { context.algebra.change(base, it, Operator.Subtract) }
    }

    private fun phrase(role: WordRole, combine: (RuleContext, Operand, Operand) -> Outcome?): RulePart =
        InfixPart(Trigger.Word(role), Level.Phrase, right = Level.Phrase, combine = combine)

    /** A discount and the price, in any order. */
    private fun discounted(trigger: Trigger): RulePart =
        InfixPart(trigger, Level.Phrase, right = Level.Neighbour) { context, left, right ->
            when {
                left.discount() != null && !right.isPercent() -> takeOff(context, left, right)
                right.discount() != null && !left.isPercent() -> takeOff(context, right, left)
                else -> null
            }
        }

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
}
