package net.akazakov.unitcast.parser.rules.lasting

import net.akazakov.unitcast.parser.core.Reason
import net.akazakov.unitcast.parser.core.language.WordRole
import net.akazakov.unitcast.parser.core.rule.ContextRule
import net.akazakov.unitcast.parser.core.rule.InfixPart
import net.akazakov.unitcast.parser.core.rule.Level
import net.akazakov.unitcast.parser.core.rule.Outcome
import net.akazakov.unitcast.parser.core.rule.RulePart
import net.akazakov.unitcast.parser.core.rule.Trigger
import net.akazakov.unitcast.parser.core.rule.ValueType

/**
 * The word `for`, role `for`: something goes on for an amount, usually a duration.
 *
 * | Left | Right | Result |
 * |---|---|---|
 * | a value with the dimension of the right side in a written denominator | a quantity | multiplied |
 * | a unit that implies such a denominator | a quantity | multiplied |
 * | anything else | anything else | incompatible |
 */
public object ForRule : ContextRule {
    private val lasting = WordRole("for")

    override val id: String = "for"

    override val parts: List<RulePart> =
        listOf(
            InfixPart(Trigger.Word(lasting), Level.Product, right = Level.Phrase) { context, left, right ->
                val isQuantity = right.type.kind == ValueType.Kind.Quantity
                val isImplied = isQuantity && left.type.impliedRate?.denominator == right.type.dimension
                if (isImplied || context.algebra.cancels(left, right)) {
                    context.algebra.multiply(left, right)
                } else {
                    Outcome.Rejected(Reason.IncompatibleUnits)
                }
            },
        )
}
