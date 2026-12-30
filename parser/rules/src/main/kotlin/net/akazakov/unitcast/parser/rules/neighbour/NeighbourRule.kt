package net.akazakov.unitcast.parser.rules.neighbour

import net.akazakov.unitcast.parser.core.catalog.CatalogUnit
import net.akazakov.unitcast.parser.core.rule.ContextRule
import net.akazakov.unitcast.parser.core.rule.InfixPart
import net.akazakov.unitcast.parser.core.rule.Level
import net.akazakov.unitcast.parser.core.rule.Operand
import net.akazakov.unitcast.parser.core.rule.Outcome
import net.akazakov.unitcast.parser.core.rule.RuleContext
import net.akazakov.unitcast.parser.core.rule.RulePart
import net.akazakov.unitcast.parser.core.rule.Trigger
import net.akazakov.unitcast.parser.core.tree.Quantity
import net.akazakov.unitcast.parser.core.tree.UnitExpression

/**
 * Quantities next to each other, without a word: `5 bloops 3 blips` is their sum.
 *
 * Each has one unit, all have the same dimension, and each unit is smaller than the one before it. Units that
 * divide the last one divide the whole chain: `5 bloops 3 blips/zork`. The rule does not apply to anything else or
 * after a parenthesis, so such values lack an operator.
 */
public object NeighbourRule : ContextRule {
    override val id: String = "neighbour"

    override val parts: List<RulePart> =
        listOf(
            InfixPart(Trigger.Adjacent, Level.Neighbour, right = Level.Join) { context, left, right ->
                val previous = unitOf(left.chain.lastOrNull() ?: left)
                val next = largestUnitOf(right)
                val isDescending = previous != null &&
                    next != null &&
                    previous.dimension == next.dimension &&
                    previous.sizeRank > next.sizeRank
                if (isDescending && !left.isGrouped) join(context, left, right) else null
            },
        )

    private fun join(context: RuleContext, left: Operand, right: Operand): Outcome {
        val quantity = right.node as Quantity
        val divisors = UnitExpression(quantity.unit.factors.drop(1))
        return if (divisors.factors.isEmpty()) {
            context.algebra.add(left, right).then { sum ->
                Outcome.Accepted(Operand(sum.node, sum.type, chain = left.chain.ifEmpty { listOf(left) } + right))
            }
        } else {
            val undivided = quantity.copy(unit = UnitExpression(quantity.unit.factors.take(1)))
            // The left side is an amount of the same dimension.
            context.algebra.add(left, Operand(undivided, left.type)).then { context.algebra.perUnit(it, divisors) }
        }
    }

    /** The unit of a quantity that has only one. */
    private fun unitOf(operand: Operand): CatalogUnit? =
        largestUnitOf(operand)?.takeIf { (operand.node as Quantity).unit.factors.size == 1 }

    /** The unit of a quantity, all other units of which divide it. */
    private fun largestUnitOf(operand: Operand): CatalogUnit? {
        val factors = (operand.node as? Quantity)?.unit?.factors ?: return null
        return factors.first().takeIf { it.exponent == 1 && factors.drop(1).all { next -> next.exponent < 0 } }?.unit
    }
}
