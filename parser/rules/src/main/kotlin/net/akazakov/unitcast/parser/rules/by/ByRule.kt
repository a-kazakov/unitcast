package net.akazakov.unitcast.parser.rules.by

import net.akazakov.unitcast.parser.core.Reason
import net.akazakov.unitcast.parser.core.language.WordRole
import net.akazakov.unitcast.parser.core.rule.ContextRule
import net.akazakov.unitcast.parser.core.rule.InfixPart
import net.akazakov.unitcast.parser.core.rule.Level
import net.akazakov.unitcast.parser.core.rule.Operand
import net.akazakov.unitcast.parser.core.rule.Outcome
import net.akazakov.unitcast.parser.core.rule.RuleContext
import net.akazakov.unitcast.parser.core.rule.RulePart
import net.akazakov.unitcast.parser.core.rule.Trigger
import net.akazakov.unitcast.parser.core.rule.ValueType
import net.akazakov.unitcast.parser.core.tree.Quantity

/**
 * The word `by`, role `by`: the sides of an area or a volume.
 *
 * Multiplies its two sides. Numbers without a unit take the unit of a quantity that ends the chain, so
 * `3 by 4 by 5 blips` has three sides in that unit. A number in parentheses stays a number. Moments are
 * incompatible. Quantities of different dimensions are no sides either. A quantity that nothing has as a side, such as
 * a price, is only multiplied by the numbers. Two of them are multiplied if the word has no other meaning.
 */
public object ByRule : ContextRule {
    override val id: String = "by"

    override val parts: List<RulePart> =
        listOf(
            InfixPart(Trigger.Word(WordRole("by")), Level.Phrase, right = Level.Unary) { context, left, right ->
                val sides = left.chain.ifEmpty { listOf(left) }
                val last = (right.node as? Quantity)?.takeIf { context.isSide(right.type.dimension) }
                val quantities = (sides + right).filter { it.type.kind == ValueType.Kind.Quantity }
                val lacksUnits = !left.isGrouped && sides.all { it.type.kind == ValueType.Kind.Number }
                when {
                    last != null && lacksUnits -> multiply(context, sides.map { it.withUnitOf(right, last) } + right)

                    quantities.isMixed() -> Outcome.Rejected(Reason.IncompatibleUnits)

                    quantities.size > 1 && quantities.none { context.isSide(it.type.dimension) } ->
                        multiply(context, listOf(left, right), sides + right).asFallback(isUnlikely = true)

                    else -> multiply(context, listOf(left, right), sides + right)
                }
            },
        )

    private fun multiply(context: RuleContext, factors: List<Operand>, chain: List<Operand> = factors): Outcome =
        factors.drop(1)
            .fold<Operand, Outcome>(Outcome.Accepted(factors.first())) { product, factor ->
                product.then { context.algebra.multiply(it, factor) }
            }.then { Outcome.Accepted(Operand(it.node, it.type, chain)) }

    private fun List<Operand>.isMixed() = distinctBy { it.type.dimension }.size > 1

    private fun Operand.withUnitOf(quantity: Operand, node: Quantity): Operand =
        Operand(Quantity(this.node, node.unit, this.node.span), quantity.type)
}
