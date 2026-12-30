package net.akazakov.unitcast.parser.rules.percent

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
import net.akazakov.unitcast.parser.core.rule.SignPart
import net.akazakov.unitcast.parser.core.rule.TargetMatch
import net.akazakov.unitcast.parser.core.rule.TargetPart
import net.akazakov.unitcast.parser.core.rule.Trigger
import net.akazakov.unitcast.parser.core.rule.ValueType
import net.akazakov.unitcast.parser.core.tree.Operator
import net.akazakov.unitcast.parser.core.tree.Percent
import net.akazakov.unitcast.parser.core.tree.Target

/**
 * Percentages, roles `percent`, `of`, `off` and `on`.
 *
 * | Text | Result |
 * |---|---|
 * | `p %` after a number without a unit | a percentage |
 * | a conversion to `%` | a percentage; only for values without a dimension |
 * | `p % of x`, `n of x` | p % × x, n × x; nothing else can come before `of` |
 * | `p % off x` | x − p % × x |
 * | `y off x` for equal dimensions | x − y |
 * | `p % on x` | x + p % × x; nothing but a percentage can come before `on` |
 * | `x + p %`, `x - p %` | x ± p % × x, unless x is a percentage itself or a moment |
 *
 * `of`, `off` and `on` bind to the next value only. Moments are incompatible.
 */
public object PercentRule : ContextRule {
    private val percent = WordRole("percent")
    private val of = WordRole("of")
    private val off = WordRole("off")
    private val on = WordRole("on")

    override val id: String = "percent"

    override val parts: List<RulePart> =
        listOf(
            PostfixPart(percent, PostfixLevel.Number) { _, operand, word ->
                val node = Percent(operand.node, operand.node.span.union(word))
                Outcome.Accepted(Operand(node, ValueType.Percent))
            },
            TargetPart(setOf(percent)) { scope ->
                listOfNotNull(scope.roleAt(scope.start, percent)).map { TargetMatch.Found(it.end, Target.Percent) }
            },
            phrase(of) { context, left, right ->
                if (left.type.isPlain) context.algebra.multiply(left, right) else incompatible
            },
            phrase(off) { context, left, right -> context.algebra.change(right, left, Operator.Subtract) },
            phrase(on) { context, left, right ->
                val isPart = left.isPercent() && !right.isPercent()
                if (isPart) context.algebra.change(right, left, Operator.Add) else incompatible
            },
            sign(Operator.Add),
            sign(Operator.Subtract),
        )

    private val incompatible = Outcome.Rejected(Reason.IncompatibleUnits)

    private fun phrase(role: WordRole, combine: (RuleContext, Operand, Operand) -> Outcome): RulePart =
        InfixPart(Trigger.Word(role), Level.Phrase, right = Level.Phrase, combine)

    /** A percentage after a sign is a fraction of the value before it. */
    private fun sign(operator: Operator): RulePart = SignPart(operator) { context, left, right ->
        val isChange = right.isPercent() && !left.isPercent() && !left.type.isMoment
        if (isChange) context.algebra.change(left, right, operator) else null
    }

    private fun Operand.isPercent(): Boolean = type.kind == ValueType.Kind.Percent
}
