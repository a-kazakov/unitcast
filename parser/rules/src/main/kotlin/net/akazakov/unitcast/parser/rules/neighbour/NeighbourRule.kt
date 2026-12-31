package net.akazakov.unitcast.parser.rules.neighbour

import net.akazakov.unitcast.parser.core.catalog.CatalogUnit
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
import net.akazakov.unitcast.parser.core.rule.ValueType
import net.akazakov.unitcast.parser.core.tree.Quantity
import net.akazakov.unitcast.parser.core.tree.UnitExpression
import net.akazakov.unitcast.parser.core.tree.isBelowOne
import java.math.BigDecimal

/**
 * Quantities next to each other, without a word: `5 bloops 3 blips` is their sum.
 *
 * Each has one unit, all have the same dimension and a constant ratio, and each unit is smaller than the one before
 * it. A number without a unit has the usual part of the unit before it, if the catalog knows one. Units that
 * divide the last one divide the whole chain: `5 bloops 3 blips/zork`.
 *
 * The word `and`, role `and`, may stand between them. After it a number below one is a part of the unit before it:
 * `5 bloops and a half`.
 *
 * At the beginning, one of the first unit needs no number before the words: `bloop and 3 blips`.
 *
 * The word `and-half` after a unit is half of one: `5 bloops and-half`.
 *
 * The rule does not apply to anything else or
 * after a parenthesis, so such values lack an operator.
 */
public object NeighbourRule : ContextRule {
    private val and = WordRole("and")
    private val andHalf = WordRole("and-half")
    private val from = WordRole("from")

    override val id: String = "neighbour"

    override val parts: List<RulePart> =
        listOf(
            InfixPart(Trigger.Adjacent, Level.Neighbour, right = Level.Join) { context, left, right ->
                joinSmaller(context, left, right) ?: joinNumber(context, left, right)
            },
            LiteralPart(setOf(and, andHalf), ::readOne),
            joinedByWord(isRate = false),
            joinedByWord(isRate = true),
            PostfixPart(andHalf, PostfixLevel.Neighbour) { context, operand, word ->
                joinPart(context, operand, Operand.number(BigDecimal("0.5"), word))
            },
        )

    /** The first unit of the query, without a number and before one of the words, is one of it. */
    private fun readOne(scope: LiteralScope): List<LiteralMatch> {
        val units = if (scope.start == 0) scope.unitsAt(0) else emptyList()
        // Before a word that also starts a range, the unit is rather the one of the answer.
        val joined = units.filter { unit -> listOf(and, andHalf).any { scope.roleAt(unit.end, it) != null } }
        return joined.filter { scope.roleAt(it.end, from) == null }.mapNotNull {
            val one = Operand.number(BigDecimal.ONE, scope.span(0, 1))
            it.toLiteral { unit -> scope.context.algebra.quantity(one, unit) }
        }
    }

    /** A rate after the word rather belongs to another meaning of the word, if it has one. */
    private fun joinedByWord(isRate: Boolean): RulePart =
        InfixPart(Trigger.Word(and), Level.Neighbour, right = Level.Join, isUnusual = isRate) { context, left, right ->
            if (right.type.denominators.isNotEmpty() == isRate) {
                joinSmaller(context, left, right) ?: joinPart(context, left, right)
            } else {
                null
            }
        }

    private fun joinSmaller(context: RuleContext, left: Operand, right: Operand): Outcome? {
        val previous = unitOf(left.chain.lastOrNull() ?: left)
        val next = largestUnitOf(right)
        val isDescending = previous != null &&
            next != null &&
            previous.dimension == next.dimension &&
            previous.standard == next.standard &&
            previous.sizeRank > next.sizeRank
        return if (isDescending && !left.isGrouped) join(context, left, right) else null
    }

    /** A part of one has the unit of the quantity before it. */
    private fun joinPart(context: RuleContext, left: Operand, part: Operand): Outcome? {
        val unit = unitOf(left.chain.lastOrNull() ?: left)
        return if (unit != null && part.node.isBelowOne()) joinWith(unit, context, left, part) else null
    }

    /** A number directly after a unit has the unit that is usually left out there. */
    private fun joinNumber(context: RuleContext, left: Operand, number: Operand): Outcome? {
        val unit = unitOf(left.chain.lastOrNull() ?: left)?.part
        return if (unit != null) joinWith(unit, context, left, number) else null
    }

    private fun joinWith(unit: CatalogUnit, context: RuleContext, left: Operand, number: Operand): Outcome? {
        if (left.isGrouped || number.type.kind != ValueType.Kind.Number) return null
        return context.algebra.quantity(number, unit).then { join(context, left, it) }
    }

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
