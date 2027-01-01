package net.akazakov.unitcast.parser.rules.change

import net.akazakov.unitcast.parser.core.language.WordRole
import net.akazakov.unitcast.parser.core.rule.ContextRule
import net.akazakov.unitcast.parser.core.rule.LiteralMatch
import net.akazakov.unitcast.parser.core.rule.LiteralPart
import net.akazakov.unitcast.parser.core.rule.LiteralScope
import net.akazakov.unitcast.parser.core.rule.Operand
import net.akazakov.unitcast.parser.core.rule.Outcome
import net.akazakov.unitcast.parser.core.rule.RuleContext
import net.akazakov.unitcast.parser.core.rule.RulePart
import net.akazakov.unitcast.parser.core.tree.Call
import net.akazakov.unitcast.parser.core.tree.MathFunction
import net.akazakov.unitcast.parser.core.tree.Quantity
import net.akazakov.unitcast.parser.core.tree.Target
import net.akazakov.unitcast.parser.core.tree.foldedOrNull

/** Longer numbers than these are not looked at to find out the sign of the old value. */
private const val MAX_DIGITS = 100

/**
 * How much a value has changed, role `percent-change`: `percent-change from a to b` is (b − a) ÷ a as a percentage.
 *
 * The divisor is the size of a without its sign, so that a growth from a value below zero stays a growth.
 * Before the first value may stand `from`, `of` or `between`, and between the two stands `to`, `until` or `and`. Both
 * have the same dimension.
 */
public object ChangeRule : ContextRule {
    private val change = WordRole("percent-change")
    private val openings = listOf("from", "of", "between").map(::WordRole)
    private val middles = listOf("to", "until", "and").map(::WordRole)

    override val id: String = "change"

    override val parts: List<RulePart> = listOf(LiteralPart((openings + middles + change).toSet(), ::read))

    private fun read(scope: LiteralScope): List<LiteralMatch> {
        val word = scope.roleAt(scope.start, change) ?: return emptyList()
        val start = scope.endOf(openings, word.end) ?: word.end
        return scope.expressionsAt(start).flatMap { old ->
            val values = scope.endOf(middles, old.end)?.let(scope::expressionsAt).orEmpty()
            values.mapNotNull { new -> old.toLiteral(new, scope.context::change) }
        }
    }

    private fun LiteralScope.endOf(roles: List<WordRole>, index: Int): Int? =
        roles.firstNotNullOfOrNull { roleAt(index, it) }?.end
}

private fun RuleContext.change(old: Operand, new: Operand): Outcome {
    val span = old.node.span.union(new.node.span)
    return algebra.subtract(new, old)
        .then { algebra.divide(it, old.withoutSign()) }
        .then { algebra.convert(it, Target.Percent, span) }
}

/** The absolute value, if it is not plain that the value is above zero. */
private fun Operand.withoutSign(): Operand {
    val number = (node as? Quantity)?.magnitude ?: node
    val isPositive = number.foldedOrNull(MAX_DIGITS)?.let { it.sign >= 0 } == true
    return if (isPositive) this else Operand(Call(MathFunction.Absolute, listOf(node), node.span), type)
}
