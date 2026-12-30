package net.akazakov.unitcast.parser.rules.over

import net.akazakov.unitcast.parser.core.language.WordRole
import net.akazakov.unitcast.parser.core.rule.ContextRule
import net.akazakov.unitcast.parser.core.rule.InfixPart
import net.akazakov.unitcast.parser.core.rule.Level
import net.akazakov.unitcast.parser.core.rule.Operand
import net.akazakov.unitcast.parser.core.rule.RulePart
import net.akazakov.unitcast.parser.core.rule.Trigger
import net.akazakov.unitcast.parser.core.rule.isRateFor
import net.akazakov.unitcast.parser.core.rule.spread

/**
 * The word `over`, role `over`: an amount or a rate over an amount, usually a duration.
 *
 * | Left | Right | Result |
 * |---|---|---|
 * | a value with this dimension in a written or implied denominator | a quantity | multiplied |
 * | a value | a rate with this dimension in a denominator | multiplied, if no equally likely reading divides |
 * | any other value | any value | divided |
 *
 * It takes the factor on its left, as in `a + b over c`, or the whole sum if only that has the right dimension.
 * Moments are incompatible.
 */
public object OverRule : ContextRule {
    private val over = WordRole("over")

    override val id: String = "over"

    override val parts: List<RulePart> = listOf(
        part(Level.Product, Level.Phrase),
        part(Level.Conversion, Level.Sum),
        rate(Level.Product, Level.Phrase),
        rate(Level.Conversion, Level.Sum),
    )

    private fun part(level: Level, right: Level): RulePart =
        InfixPart(Trigger.Word(over), level, right) { context, left, duration ->
            if (duration.isOnlyRateFor(left)) null else context.algebra.spread(left, duration)
        }

    private fun rate(level: Level, right: Level): RulePart =
        InfixPart(Trigger.Word(over), level, right, isUnusual = true) { context, left, rate ->
            if (rate.isOnlyRateFor(left)) context.algebra.spread(left, rate) else null
        }

    private fun Operand.isOnlyRateFor(amount: Operand): Boolean = isRateFor(amount) && !amount.isRateFor(this)
}
