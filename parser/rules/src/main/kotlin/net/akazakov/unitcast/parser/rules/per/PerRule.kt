package net.akazakov.unitcast.parser.rules.per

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
import net.akazakov.unitcast.parser.core.rule.RulePart
import net.akazakov.unitcast.parser.core.rule.ScopeMatch
import net.akazakov.unitcast.parser.core.rule.Trigger
import net.akazakov.unitcast.parser.core.rule.UnitJoinPart
import net.akazakov.unitcast.parser.core.rule.WrittenUnit
import net.akazakov.unitcast.parser.core.rule.cancelOrDivide
import net.akazakov.unitcast.parser.core.token.Token
import net.akazakov.unitcast.parser.core.tree.Quantity
import net.akazakov.unitcast.parser.core.tree.UnitExpression
import java.math.BigDecimal

/**
 * The words `per`, role `per`, and `per-after`, which comes after the unit or the amount in the denominator and before
 * the
 * value above it. A slash means the same between two units at the beginning of the query.
 *
 * | Left | Right | Result |
 * |---|---|---|
 * | a unit | a unit | one unit, the left divided by the right |
 * | a value whose text has the dimension of the right side in a denominator | a quantity | multiplied |
 * | any other value | a quantity | divided |
 * | nothing but a unit | a unit of the same dimension | one of the right, shown in the left |
 *
 * Only a *written* denominator is cancelled, not one that a unit implies. Moments, and a right side that is
 * not a quantity, are incompatible.
 */
public object PerRule : ContextRule {
    private val per = WordRole("per")
    private val perAfter = WordRole("per-after")

    override val id: String = "per"

    override val parts: List<RulePart> =
        listOf(
            UnitJoinPart(per),
            InfixPart(Trigger.Word(per), Level.Product, right = Level.Phrase) { context, left, right ->
                context.algebra.cancelOrDivide(left, right)
            },
            InfixPart(Trigger.Word(perAfter), Level.Phrase, right = Level.Phrase) { context, left, right ->
                context.algebra.cancelOrDivide(right, left)
            },
            LiteralPart(setOf(per), ::readFactor),
            LiteralPart(setOf(perAfter), ::readUnitFirst),
        )

    /** A unit without a number, the word, and the value for one of the unit. */
    private fun readUnitFirst(scope: LiteralScope): List<LiteralMatch> =
        scope.unitNamesAt(scope.start).flatMap { unit ->
            val word = scope.roleAt(unit.end, perAfter)
            word?.let { scope.expressionsAt(it.end) }.orEmpty().mapNotNull { value ->
                unit.toLiteral(value) { below, above ->
                    val isAmount = above.node is Quantity || above.type.isPlain
                    if (isAmount) scope.context.algebra.perUnit(above, below.expression.inverse()) else null
                }
            }
        }

    private fun UnitExpression.inverse() = UnitExpression(factors.map { it.copy(exponent = -it.exponent) })

    /** Two units of one dimension with nothing before them ask how many of the first are in the second. */
    private fun readFactor(scope: LiteralScope): List<LiteralMatch> {
        // After a word, the unit belongs to it.
        val isPossible = scope.start == 0 || scope.token(scope.start - 1) is Token.Symbol
        return if (isPossible) scope.unitNamesAt(scope.start).flatMap { readFactor(scope, it) } else emptyList()
    }

    private fun readFactor(scope: LiteralScope, shown: ScopeMatch<WrittenUnit>): List<LiteralMatch> {
        val slash = (shown.end + 1)
            .takeIf { scope.start == 0 && (scope.token(shown.end) as? Token.Symbol)?.text == "/" }
        val index = scope.roleAt(shown.end, per)?.end ?: slash
        return index?.let(scope::unitsAt).orEmpty().mapNotNull { counted ->
            val span = scope.span(scope.start, counted.end)
            shown.toLiteral(counted) { target, unit -> convertOne(scope, unit, target, span) }
        }
    }

    private fun convertOne(scope: LiteralScope, unit: WrittenUnit, target: WrittenUnit, span: Span): Outcome? {
        val algebra = scope.context.algebra
        val one = Operand.number(BigDecimal.ONE, unit.expression.factors.first().span)
        return target.toTarget()?.takeIf { unit.type.dimension == target.type.dimension }?.let { shown ->
            algebra.quantity(one, unit).then { algebra.convert(it, shown, span) }
        }
    }
}
