package net.akazakov.unitcast.parser.rules.lasting

import net.akazakov.unitcast.parser.core.Reason
import net.akazakov.unitcast.parser.core.language.WordRole
import net.akazakov.unitcast.parser.core.rule.ContextRule
import net.akazakov.unitcast.parser.core.rule.InfixPart
import net.akazakov.unitcast.parser.core.rule.Level
import net.akazakov.unitcast.parser.core.rule.Outcome
import net.akazakov.unitcast.parser.core.rule.RulePart
import net.akazakov.unitcast.parser.core.rule.Trigger
import net.akazakov.unitcast.parser.core.rule.isRateFor
import net.akazakov.unitcast.parser.core.rule.isWholeRateFor
import net.akazakov.unitcast.parser.core.rule.spread

/**
 * The word `for`, role `for`: an amount or a rate for an amount.
 *
 * | Left | Right | Result |
 * |---|---|---|
 * | a rate, one denominator of which is a factor of the right side | a quantity | multiplied |
 * | a quantity | a rate, one denominator of which is a factor of the left side | multiplied |
 * | any other quantity | any amount | divided |
 * | a number without a unit | anything | incompatible |
 *
 * It takes the factor on its left, or the whole sum if only that has the right dimension.
 */
public object ForRule : ContextRule {
    private val lasting = WordRole("for")

    override val id: String = "for"

    override val parts: List<RulePart> =
        listOf(
            wholeRate(Level.Product),
            wholeRate(Level.Conversion),
            part(Level.Product, Level.Phrase),
            part(Level.Conversion, Level.Sum),
        )

    private fun wholeRate(level: Level): RulePart =
        InfixPart(Trigger.Word(lasting), level, right = Level.Product, isWhole = true) { context, left, rate ->
            val isRate = rate.type.denominators.isNotEmpty() && rate.isRateFor(left) && rate.isWholeRateFor(left)
            if (isRate) context.algebra.multiply(left, rate) else null
        }

    private fun part(level: Level, right: Level): RulePart =
        InfixPart(Trigger.Word(lasting), level, right) { context, left, amount ->
            val isNumber = left.type.isPlain && !left.isRateFor(amount)
            if (isNumber) Outcome.Rejected(Reason.IncompatibleUnits) else context.algebra.spread(left, amount)
        }
}
