package net.akazakov.unitcast.parser.rules.article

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
import net.akazakov.unitcast.parser.core.rule.RulePart
import net.akazakov.unitcast.parser.core.rule.SignPart
import net.akazakov.unitcast.parser.core.rule.Trigger
import net.akazakov.unitcast.parser.core.rule.UnitJoinPart
import net.akazakov.unitcast.parser.core.rule.ValueType
import net.akazakov.unitcast.parser.core.rule.cancelOrDivide
import net.akazakov.unitcast.parser.core.rule.cancels
import net.akazakov.unitcast.parser.core.rule.isMoney
import net.akazakov.unitcast.parser.core.rule.isRateFor
import net.akazakov.unitcast.parser.core.rule.totalOf
import net.akazakov.unitcast.parser.core.rule.totalOfEach
import net.akazakov.unitcast.parser.core.tree.Operator
import java.math.BigDecimal

/**
 * The words `a`, `an`, `each` and `every`, roles `article` and `each`.
 *
 * - `article` before a unit is the number one. A name that says how many units it means needs no number at all.
 * - Both between two units divide the first by the second, like a unit after `per`.
 * - `each` before a quantity multiplies if the quantity cancels a written denominator on the left, and
 *   divides otherwise. Moments and a right side without a unit are incompatible. A rate for what is on
 *   the left is applied, and any other price is the one for each of it, because nobody divides by a price.
 * - `each` after a value says that it is the amount for one. By itself it is this amount; multiplied by how many there
 *   are, it is the total, of the unit of the amount. The rule for `for` does the same.
 */
public object ArticleRule : ContextRule {
    private val article = WordRole("article")
    private val each = WordRole("each")

    override val id: String = "article"

    override val parts: List<RulePart> =
        listOf(
            LiteralPart(setOf(article), ::readOne),
            UnitJoinPart(article),
            UnitJoinPart(each, canEnd = true),
            InfixPart(
                Trigger.Word(each),
                Level.Product,
                right = Level.Phrase,
                isPossibleAt = { !it.isBeforeArticle() },
            ) { context, left, right ->
                val isAmount = left.type.kind == ValueType.Kind.Quantity && !context.algebra.cancels(left, right)
                when {
                    isAmount && right.isRateFor(left) -> context.algebra.multiply(left, right)
                    isAmount && right.isMoney && !left.isMoney -> context.algebra.totalOf(left, right).asFallback()
                    else -> context.algebra.cancelOrDivide(left, right)
                }
            },
            PostfixPart(each, PostfixLevel.Neighbour) { _, amount, _ ->
                Outcome.Accepted(amount.forEach())
            },
            SignPart(Operator.Multiply) { context, left, right -> context.algebra.totalOfEach(left, right) },
        )

    /** In `5 blips each a zork`, the article is the one that divides. */
    private fun LiteralScope.isBeforeArticle(): Boolean = roleAt(start, each)?.let { roleAt(it.end, article) } != null

    private fun readOne(scope: LiteralScope): List<LiteralMatch> {
        val word = scope.roleAt(scope.start, article)
        val end = word?.end ?: scope.start
        val one = Operand.number(BigDecimal.ONE, scope.span(scope.start, maxOf(end, scope.start + 1)))
        return scope.unitsAt(end).mapNotNull { unit ->
            unit.toLiteral { name ->
                if (word != null || name.hasOwnCount) scope.context.algebra.quantity(one, name) else null
            }
        }
    }
}
