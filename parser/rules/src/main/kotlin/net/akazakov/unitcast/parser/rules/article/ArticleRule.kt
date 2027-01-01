package net.akazakov.unitcast.parser.rules.article

import net.akazakov.unitcast.parser.core.Reason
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
import net.akazakov.unitcast.parser.core.rule.UnitJoinPart
import net.akazakov.unitcast.parser.core.rule.ValueType
import net.akazakov.unitcast.parser.core.rule.cancelOrDivide
import net.akazakov.unitcast.parser.core.rule.cancels
import net.akazakov.unitcast.parser.core.rule.isCounted
import net.akazakov.unitcast.parser.core.rule.isPrice
import net.akazakov.unitcast.parser.core.rule.isRate
import net.akazakov.unitcast.parser.core.rule.isRateOf
import java.math.BigDecimal

/**
 * The words `a`, `an`, `each` and `every`, roles `article` and `each`.
 *
 * - `article` before a unit is the number one. A name that says how many units it means needs no number at all.
 * - Both between two units divide the first by the second, like a unit after `per`.
 * - `each` before a quantity multiplies if the quantity cancels a written denominator on the left, and
 *   divides otherwise. Moments and a right side without a unit are incompatible. The rule does not apply if something
 *   else may be meant, such as a total: to a price, a rate or things that are counted on the right.
 * - `each` behind an amount marks it as the amount for one. The core makes the total of it, and by itself it is this
 *   amount.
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
            before(Level.Product, isWhole = true) { context, left, right ->
                // So that the word does not take only the part before the slash.
                val isRate = right.isRateOf(left) && !right.type.dimension.isNone
                val isSplit = isRate && !context.algebra.cancels(left, right)
                if (isSplit) Outcome.Rejected(Reason.IncompatibleUnits) else null
            },
            before(Level.Phrase) { context, left, right ->
                if (context.divides(left, right)) context.algebra.cancelOrDivide(left, right) else null
            },
            PostfixPart(each, PostfixLevel.Neighbour) { _, amount, _ ->
                if (amount.type.kind == ValueType.Kind.Quantity) Outcome.Accepted(amount.forEach()) else null
            },
        )

    /** The word before an amount on its [right] side. */
    private fun before(
        right: Level,
        isWhole: Boolean = false,
        combine: (RuleContext, Operand, Operand) -> Outcome?,
    ): RulePart = InfixPart(
        Trigger.Word(each),
        Level.Product,
        right,
        isWhole,
        isPossibleAt = { !it.isBeforeArticle() },
        combine = combine,
    )

    /** In `5 blips each a zork`, the article is the one that divides. */
    private fun LiteralScope.isBeforeArticle(): Boolean = roleAt(start, each)?.let { roleAt(it.end, article) } != null

    private fun RuleContext.divides(left: Operand, right: Operand): Boolean =
        algebra.cancels(left, right) || !(right.isPrice || right.isRate || right.isCounted)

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
