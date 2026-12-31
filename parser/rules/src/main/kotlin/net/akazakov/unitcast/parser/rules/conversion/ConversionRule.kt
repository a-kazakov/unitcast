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
import net.akazakov.unitcast.parser.core.rule.Outcome
import net.akazakov.unitcast.parser.core.rule.RulePart
import net.akazakov.unitcast.parser.core.rule.ScopeMatch
import net.akazakov.unitcast.parser.core.rule.Trigger
import net.akazakov.unitcast.parser.core.rule.ValueType
import net.akazakov.unitcast.parser.core.rule.WrittenUnit
import net.akazakov.unitcast.parser.core.rule.spread
import net.akazakov.unitcast.parser.core.token.ARROW
import net.akazakov.unitcast.parser.core.token.Token
import net.akazakov.unitcast.parser.core.token.howMany
import java.math.BigDecimal

/**
 * The words `in` and `to`, roles `in` and `to`.
 *
 * Before a target, such as a unit without a number or a time zone, both convert the whole value on the left.
 * If its dimension is neither that of the target nor the inverse of it, they are incompatible. A target that fits what
 * the value has in the numerator keeps the units below it: `5 bloops/zork in blips` is in blips for each zork.
 * A word that asks for a number does the same between a value and a unit: `3 bloops how many blips`.
 *
 * A unit without a number at the beginning of the query is one of it before any conversion: `bloop in blips`.
 * Before `in` and an amount of its dimension it is the target: `blips in a bloop`, `blips in 3 bloops`.
 *
 * `in` between two quantities multiplies everything on the left by the right side if this cancels a denominator on
 * the left, written or implied by a unit: a price for each month in three months. Otherwise it divides: a distance in
 * a duration. Without a unit on the left there is nothing to divide, and the rule does not apply.
 */
public object ConversionRule : ContextRule {
    private val within = WordRole("in")
    private val to = WordRole("to")
    private val conversions = listOf(within, to, WordRole("into"), howMany)

    override val id: String = "conversion"

    override val parts: List<RulePart> =
        listOf(
            ConversionPart(within),
            ConversionPart(to),
            ConversionPart(howMany),
            LiteralPart(conversions.toSet(), ::readUnit),
            InfixPart(Trigger.Word(within), Level.Conversion, right = Level.Sum) { context, left, right ->
                val areQuantities = listOf(left, right).all { it.type.kind == ValueType.Kind.Quantity }
                if (areQuantities) context.algebra.spread(left, right, isPriceUnlikely = true) else null
            },
        )

    private fun readUnit(scope: LiteralScope): List<LiteralMatch> {
        if (scope.start > 0) return emptyList()
        val units = scope.unitsAt(scope.start)
        return units.flatMap { unit ->
            val amounts = readAmount(scope, unit)
            val one = if (amounts.isEmpty() || isBeforeUnit(scope, unit)) readOne(scope, unit) else null
            amounts + listOfNotNull(one)
        }
    }

    /** An amount after the word `in`, which is to be shown in the [unit] before it. */
    private fun readAmount(scope: LiteralScope, unit: ScopeMatch<WrittenUnit>): List<LiteralMatch> {
        val word = scope.roleAt(unit.end, within) ?: return emptyList()
        return scope.expressionsAt(word.end).mapNotNull { amount ->
            unit.toLiteral(amount) { shown, value ->
                val target = shown.toTarget()?.takeIf { shown.type.dimension == value.type.dimension }
                target?.let { scope.context.algebra.convert(value, it, scope.span(scope.start, amount.end)) }
            }
        }.filter { it.outcome is Outcome.Accepted }
    }

    /** Whether a unit follows the word `in` after the [unit]: with a word for a thousand that is a unit as well. */
    private fun isBeforeUnit(scope: LiteralScope, unit: ScopeMatch<WrittenUnit>): Boolean =
        scope.roleAt(unit.end, within)?.let { scope.unitsAt(it.end).isNotEmpty() } == true

    /** One of the [unit] if a conversion follows it, with a word, a sign or nothing before the target. */
    private fun readOne(scope: LiteralScope, unit: ScopeMatch<WrittenUnit>): LiteralMatch? {
        val isConverted = conversions.any { scope.roleAt(unit.end, it) != null } ||
            (scope.token(unit.end) as? Token.Symbol)?.text == ARROW ||
            scope.unitsAt(unit.end).isNotEmpty()
        return unit.takeIf { isConverted }
            ?.toLiteral { scope.context.algebra.quantity(oneAt(scope, unit.end), it) }
    }

    private fun oneAt(scope: LiteralScope, end: Int): Operand =
        Operand.number(BigDecimal.ONE, scope.span(scope.start, end))
}
