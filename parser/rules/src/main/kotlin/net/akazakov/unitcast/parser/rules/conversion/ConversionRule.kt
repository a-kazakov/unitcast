package net.akazakov.unitcast.parser.rules.conversion

import net.akazakov.unitcast.parser.core.language.WordRole
import net.akazakov.unitcast.parser.core.rule.ContextRule
import net.akazakov.unitcast.parser.core.rule.ConversionPart
import net.akazakov.unitcast.parser.core.rule.InfixPart
import net.akazakov.unitcast.parser.core.rule.Level
import net.akazakov.unitcast.parser.core.rule.RulePart
import net.akazakov.unitcast.parser.core.rule.Trigger
import net.akazakov.unitcast.parser.core.rule.ValueType

/**
 * The words `in` and `to`, roles `in` and `to`.
 *
 * Before a target, such as a unit without a number or a time zone, both convert the whole value on the left.
 * If its dimension is neither that of the target nor the inverse of it, they are incompatible.
 *
 * `in` between two quantities divides everything on the left by the right side: a distance in a duration.
 * Without a unit on the left there is nothing to divide, and the rule does not apply.
 */
public object ConversionRule : ContextRule {
    private val within = WordRole("in")
    private val to = WordRole("to")

    override val id: String = "conversion"

    override val parts: List<RulePart> =
        listOf(
            ConversionPart(within),
            ConversionPart(to),
            InfixPart(Trigger.Word(within), Level.Conversion, right = Level.Sum) { context, left, right ->
                val areQuantities = listOf(left, right).all { it.type.kind == ValueType.Kind.Quantity }
                if (areQuantities) context.algebra.divide(left, right) else null
            },
        )
}
