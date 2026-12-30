package net.akazakov.unitcast.parser.rules.over

import net.akazakov.unitcast.parser.core.language.WordRole
import net.akazakov.unitcast.parser.core.rule.ContextRule
import net.akazakov.unitcast.parser.core.rule.InfixPart
import net.akazakov.unitcast.parser.core.rule.Level
import net.akazakov.unitcast.parser.core.rule.RulePart
import net.akazakov.unitcast.parser.core.rule.Trigger
import net.akazakov.unitcast.parser.core.rule.spread

/**
 * The word `over`, role `over`: an amount or a rate over an amount, usually a duration.
 *
 * | Left | Right | Result |
 * |---|---|---|
 * | a value with this dimension in a written or implied denominator | a quantity | multiplied |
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
    )

    private fun part(level: Level, right: Level): RulePart =
        InfixPart(Trigger.Word(over), level, right) { context, left, duration ->
            context.algebra.spread(left, duration)
        }
}
