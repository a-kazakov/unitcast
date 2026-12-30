package net.akazakov.unitcast.parser.rules.article

import net.akazakov.unitcast.parser.core.language.WordRole
import net.akazakov.unitcast.parser.core.rule.ContextRule
import net.akazakov.unitcast.parser.core.rule.InfixPart
import net.akazakov.unitcast.parser.core.rule.Level
import net.akazakov.unitcast.parser.core.rule.LiteralMatch
import net.akazakov.unitcast.parser.core.rule.LiteralPart
import net.akazakov.unitcast.parser.core.rule.LiteralScope
import net.akazakov.unitcast.parser.core.rule.Operand
import net.akazakov.unitcast.parser.core.rule.RulePart
import net.akazakov.unitcast.parser.core.rule.Trigger
import net.akazakov.unitcast.parser.core.rule.UnitJoinPart
import net.akazakov.unitcast.parser.core.rule.cancelOrDivide
import java.math.BigDecimal

/**
 * The words `a`, `an`, `each` and `every`, roles `article` and `each`.
 *
 * - `article` before a unit is the number one.
 * - Both between two units divide the first by the second, like a unit after `per`.
 * - `each` before a quantity multiplies if the quantity cancels a written denominator on the left, and
 *   divides otherwise. Moments and a right side without a unit are incompatible.
 */
public object ArticleRule : ContextRule {
    private val article = WordRole("article")
    private val each = WordRole("each")

    override val id: String = "article"

    override val parts: List<RulePart> =
        listOf(
            LiteralPart(setOf(article), ::readOne),
            UnitJoinPart(article),
            UnitJoinPart(each),
            InfixPart(Trigger.Word(each), Level.Product, right = Level.Phrase) { context, left, right ->
                context.algebra.cancelOrDivide(left, right)
            },
        )

    private fun readOne(scope: LiteralScope): List<LiteralMatch> {
        val word = scope.roleAt(scope.start, article) ?: return emptyList()
        val one = Operand.number(BigDecimal.ONE, scope.span(scope.start, word.end))
        return scope.unitsAt(word.end).mapNotNull { unit ->
            unit.toLiteral { scope.context.algebra.quantity(one, it) }
        }
    }
}
