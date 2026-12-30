package net.akazakov.unitcast.parser.rules.conversion

import net.akazakov.unitcast.parser.core.language.WordRole
import net.akazakov.unitcast.parser.core.rule.ContextRule
import net.akazakov.unitcast.parser.core.rule.ConversionPart
import net.akazakov.unitcast.parser.core.rule.InfixPart
import net.akazakov.unitcast.parser.core.rule.Level
import net.akazakov.unitcast.parser.core.rule.LiteralMatch
import net.akazakov.unitcast.parser.core.rule.LiteralPart
import net.akazakov.unitcast.parser.core.rule.LiteralScope
import net.akazakov.unitcast.parser.core.rule.Operand
import net.akazakov.unitcast.parser.core.rule.RulePart
import net.akazakov.unitcast.parser.core.rule.Trigger
import net.akazakov.unitcast.parser.core.rule.ValueType
import net.akazakov.unitcast.parser.core.rule.spread
import java.math.BigDecimal

/**
 * The words `in` and `to`, roles `in` and `to`.
 *
 * Before a target, such as a unit without a number or a time zone, both convert the whole value on the left.
 * If its dimension is neither that of the target nor the inverse of it, they are incompatible.
 *
 * A unit without a number at the beginning of the query is one of it: `bloop in blips`.
 *
 * `in` between two quantities multiplies everything on the left by the right side if this cancels a denominator on
 * the left, written or implied by a unit: a price for each month in three months. Otherwise it divides: a distance in
 * a duration. Without a unit on the left there is nothing to divide, and the rule does not apply.
 */
public object ConversionRule : ContextRule {
    private val within = WordRole("in")
    private val to = WordRole("to")

    override val id: String = "conversion"

    override val parts: List<RulePart> =
        listOf(
            ConversionPart(within),
            ConversionPart(to),
            LiteralPart(setOf(within, to), ::readUnit),
            InfixPart(Trigger.Word(within), Level.Conversion, right = Level.Sum) { context, left, right ->
                val areQuantities = listOf(left, right).all { it.type.kind == ValueType.Kind.Quantity }
                if (areQuantities) context.algebra.spread(left, right) else null
            },
        )

    private fun readUnit(scope: LiteralScope): List<LiteralMatch> {
        if (scope.start > 0) return emptyList()
        return scope.unitsAt(scope.start)
            .filter { unit -> listOf(within, to).any { scope.roleAt(unit.end, it) != null } }
            .mapNotNull { unit ->
                unit.toLiteral { scope.context.algebra.quantity(oneAt(scope, unit.end), it) }
            }
    }

    private fun oneAt(scope: LiteralScope, end: Int): Operand =
        Operand.number(BigDecimal.ONE, scope.span(scope.start, end))
}
