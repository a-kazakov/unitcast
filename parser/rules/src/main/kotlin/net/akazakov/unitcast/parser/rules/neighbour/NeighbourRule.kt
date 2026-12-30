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

/**
 * Quantities next to each other, without a word: `5 bloops 3 blips` is their sum.
 *
 * Each has one unit, all have the same dimension, and each unit is smaller than the one before it. The rule
 * does not apply to anything else or after a parenthesis, so such values lack an operator.
 */
public object NeighbourRule : ContextRule {
    override val id: String = "neighbour"

    override val parts: List<RulePart> =
        listOf(
            InfixPart(Trigger.Adjacent, Level.Neighbour, right = Level.Join) { context, left, right ->
                val previous = unitOf(left.chain.lastOrNull() ?: left)
                val next = unitOf(right)
                val isDescending = previous != null &&
                    next != null &&
                    previous.dimension == next.dimension &&
                    previous.sizeRank > next.sizeRank
                if (isDescending && !left.isGrouped) join(context, left, right) else null
            },
        )

    private fun join(context: RuleContext, left: Operand, right: Operand): Outcome =
        context.algebra.add(left, right).then { sum ->
            Outcome.Accepted(Operand(sum.node, sum.type, chain = left.chain.ifEmpty { listOf(left) } + right))
        }

    /** The unit of a quantity that has only one. */
    private fun unitOf(operand: Operand): CatalogUnit? =
        (operand.node as? Quantity)?.unit?.factors?.singleOrNull()?.takeIf { it.exponent == 1 }?.unit
}
