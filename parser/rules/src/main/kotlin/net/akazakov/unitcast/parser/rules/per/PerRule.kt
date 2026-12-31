package net.akazakov.unitcast.parser.rules.per

import net.akazakov.unitcast.parser.core.Span
import net.akazakov.unitcast.parser.core.catalog.UnitSpelling.Singular
import net.akazakov.unitcast.parser.core.language.WordRole
import net.akazakov.unitcast.parser.core.rule.Algebra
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
import net.akazakov.unitcast.parser.core.token.howMany
import net.akazakov.unitcast.parser.core.token.silent
import net.akazakov.unitcast.parser.core.tree.Quantity
import net.akazakov.unitcast.parser.core.tree.UnitExpression
import java.math.BigDecimal

/**
 * The words `per`, role `per`, and `per-after`, which stands after the unit or the amount below the line and before the
 * value above it. A slash means the same between two units at the beginning of the query.
 *
 * With the role `how-many` at the beginning, two units ask the same with `per`, `in`, `to` or no word between them, and
 * the second one can be an amount.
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
    private val converting = listOf(WordRole("in"), WordRole("to"))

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
            LiteralPart(setOf(howMany), ::readQuestion),
        )

    /** A unit without a number, the word, and the value for one of the unit. */
    private fun readUnitFirst(scope: LiteralScope): List<LiteralMatch> =
        scope.unitNamesAt(scope.start).flatMap { unit ->
            val word = scope.roleAt(unit.end, perAfter)
            word?.let { scope.expressionsAt(it.end) }.orEmpty().mapNotNull { value ->
                unit.toLiteral(value) { below, above ->
                    val algebra = scope.context.algebra
                    when {
                        above.node !is Quantity && !above.type.isPlain -> null
                        below.hasOwnCount -> algebra.one(below).then { algebra.cancelOrDivide(above, it) }
                        else -> algebra.perUnit(above, below.expression.inverse())
                    }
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
        // A word that also converts does that with one of the first unit.
        val word = scope.roleAt(shown.end, per)?.takeIf { converting.none { scope.roleAt(shown.end, it) != null } }
        return readCounted(scope, shown, listOfNotNull(word?.end ?: slash))
    }

    /** In some languages the word also asks how much something is. It does so before a form for one of a unit. */
    private fun readQuestion(scope: LiteralScope): List<LiteralMatch> {
        val word = scope.roleAt(scope.start, howMany)?.takeIf { scope.start == 0 } ?: return emptyList()
        return scope.unitsAt(word.end).flatMap { shown ->
            val words = (converting + per).mapNotNull { scope.roleAt(shown.end, it)?.end } + shown.end
            // An article can have other meanings, so that the core keeps it.
            val starts = (words + words.mapNotNull { scope.roleAt(it, silent)?.end }).distinct()
            readCounted(scope, shown, starts, isQuestion = true) + starts.flatMap { readAmount(scope, shown, it) }
        }
    }

    /** How many of the unit [shown] an amount of the same dimension has. */
    private fun readAmount(scope: LiteralScope, shown: ScopeMatch<WrittenUnit>, start: Int): List<LiteralMatch> =
        scope.expressionsAt(start).mapNotNull { amount ->
            shown.toLiteral(amount) { unit, value ->
                val target = unit.toTarget()?.takeIf { value.type.dimension == unit.type.dimension }
                target?.let { scope.context.algebra.convert(value, it, scope.span(scope.start, amount.end)) }
            }
        }.filter { it.outcome is Outcome.Accepted }

    /**
     * How many of the unit [shown] are in the one that begins at one of the [starts]. If this [isQuestion], a form for
     * one of the unit is not counted, unless the other one is clearly the whole.
     */
    private fun readCounted(
        scope: LiteralScope,
        shown: ScopeMatch<WrittenUnit>,
        starts: List<Int>,
        isQuestion: Boolean = false,
    ): List<LiteralMatch> = starts.distinct().flatMap(scope::unitsAt).mapNotNull { counted ->
        val span = scope.span(scope.start, counted.end)
        shown.toLiteral(counted) { target, unit ->
            val isWhole = !isQuestion || target.singular != Singular.Asked || unit.singular == Singular.Whole
            if (isWhole) convertOne(scope, unit, target, span) else null
        }
    }

    private fun convertOne(scope: LiteralScope, unit: WrittenUnit, target: WrittenUnit, span: Span): Outcome? {
        val algebra = scope.context.algebra
        return target.toTarget()?.takeIf { unit.type.dimension == target.type.dimension }?.let { shown ->
            algebra.one(unit).then { algebra.convert(it, shown, span) }
        }
    }

    private fun Algebra.one(unit: WrittenUnit): Outcome =
        quantity(Operand.number(BigDecimal.ONE, unit.expression.factors.first().span), unit)
}
