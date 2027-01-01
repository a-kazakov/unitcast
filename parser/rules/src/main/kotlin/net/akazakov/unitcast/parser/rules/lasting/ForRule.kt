package net.akazakov.unitcast.parser.rules.lasting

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
import net.akazakov.unitcast.parser.core.rule.RulePart
import net.akazakov.unitcast.parser.core.rule.Trigger
import net.akazakov.unitcast.parser.core.rule.isRateFor
import net.akazakov.unitcast.parser.core.rule.isWholeRateFor
import net.akazakov.unitcast.parser.core.rule.spread
import net.akazakov.unitcast.parser.core.rule.startsBefore
import net.akazakov.unitcast.parser.core.rule.totalOfEach
import java.math.BigDecimal

/**
 * The word `for`, role `for`, or `for-after` behind the amount: an amount or a rate for an amount.
 *
 * | Left | Right | Result |
 * |---|---|---|
 * | an amount with `each` behind it | how many there are | the total |
 * | how many there are | an amount with `each` behind it | the total |
 * | a rate, one denominator of which is a factor of the right side | a quantity | multiplied |
 * | a quantity | a rate, one denominator of which is a factor of the left side | multiplied |
 * | a rate | a quantity of what the rate counts | the quantity divided by the rate |
 * | any other quantity | any amount | divided |
 * | a number without a unit | anything | incompatible |
 *
 * It takes the factor on its left, or the whole sum if only that has the right dimension. A unit without a number after
 * the word is one of it, unless the word also converts, role `in` or `to`: then it is the target.
 */
public object ForRule : ContextRule {
    private val lasting = WordRole("for")
    private val converting = setOf(WordRole("in"), WordRole("to"))

    override val id: String = "for"

    override val parts: List<RulePart> =
        listOf(
            wholeRate(Level.Product),
            wholeRate(Level.Conversion),
            part(Level.Product, Level.Phrase),
            part(Level.Conversion, Level.Sum),
            part(Level.Product, Level.Phrase, Trigger.Postposed(WordRole("for-after"))),
            LiteralPart(setOf(lasting), ::readOne),
        )

    private fun readOne(scope: LiteralScope): List<LiteralMatch> {
        val isAfterWord = scope.startsBefore(lasting).any { index ->
            converting.none { scope.roleAt(index, it) != null }
        }
        val one = Operand.number(BigDecimal.ONE, scope.span(scope.start, scope.start + 1))
        return if (!isAfterWord) {
            emptyList()
        } else {
            scope.unitsAt(scope.start).mapNotNull { unit -> unit.toLiteral { scope.context.algebra.quantity(one, it) } }
        }
    }

    private fun wholeRate(level: Level): RulePart =
        InfixPart(Trigger.Word(lasting), level, right = Level.Product, isWhole = true, isUnusual = true) {
                context,
                left,
                rate,
            ->
            val isRate = rate.type.denominators.isNotEmpty() && rate.isRateFor(left) && rate.isWholeRateFor(left)
            if (isRate) context.algebra.multiply(left, rate) else null
        }

    private fun part(level: Level, right: Level, trigger: Trigger = Trigger.Word(lasting)): RulePart =
        InfixPart(trigger, level, right) { context, left, amount ->
            val isNumber = left.type.isPlain && !left.isRateFor(amount)
            context.algebra.totalOfEach(left, amount)
                ?: if (isNumber) Outcome.Rejected(Reason.IncompatibleUnits) else context.algebra.spread(left, amount)
        }
}
