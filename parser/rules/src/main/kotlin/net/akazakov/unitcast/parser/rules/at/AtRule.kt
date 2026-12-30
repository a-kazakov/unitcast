package net.akazakov.unitcast.parser.rules.at

import net.akazakov.unitcast.parser.core.Reason
import net.akazakov.unitcast.parser.core.catalog.Dimension
import net.akazakov.unitcast.parser.core.language.WordRole
import net.akazakov.unitcast.parser.core.rule.ContextRule
import net.akazakov.unitcast.parser.core.rule.InfixPart
import net.akazakov.unitcast.parser.core.rule.Level
import net.akazakov.unitcast.parser.core.rule.Operand
import net.akazakov.unitcast.parser.core.rule.Outcome
import net.akazakov.unitcast.parser.core.rule.RuleContext
import net.akazakov.unitcast.parser.core.rule.RulePart
import net.akazakov.unitcast.parser.core.rule.Trigger
import net.akazakov.unitcast.parser.core.rule.ValueType
import net.akazakov.unitcast.parser.core.tree.DateValue
import net.akazakov.unitcast.parser.core.tree.Moment
import net.akazakov.unitcast.parser.core.tree.TimeOfDay

/**
 * The word `at` and its sign, role `at`.
 *
 * Between a day and a time of day it joins them into one moment. The zone is that of the time, or else the
 * zone of the user.
 *
 * Before a rate it applies the rate to the quantity on the left:
 *
 * | The left side has the dimension of | Result |
 * |---|---|
 * | the denominator of the rate | multiplied |
 * | the numerator of the rate | divided |
 * | both | ambiguous rate |
 * | neither | incompatible |
 *
 * A side of a rate matches with one of its written parts or with all of them together. A unit that implies a
 * rate, but is not written as one, is a rate too. Anything without a unit on either side is incompatible.
 */
public object AtRule : ContextRule {
    private val at = WordRole("at")

    override val id: String = "at"

    override val parts: List<RulePart> =
        listOf(
            InfixPart(Trigger.Word(at), Level.Join, right = Level.Power) { context, left, right ->
                joinDayAndTime(context, left, right)
            },
            InfixPart(Trigger.Word(at), Level.Product, right = Level.Phrase) { context, left, right ->
                applyRate(context, left, right)
            },
        )

    private fun joinDayAndTime(context: RuleContext, left: Operand, right: Operand): Outcome? {
        val day = left.node as? DateValue
        val time = right.node as? TimeOfDay
        return if (day == null || time == null) {
            null
        } else {
            val moment = Moment(day.date.atTime(time.time), time.zone ?: context.here, day.span.union(time.span))
            Outcome.Accepted(Operand(moment, ValueType.Moment))
        }
    }

    private fun applyRate(context: RuleContext, left: Operand, right: Operand): Outcome {
        val isQuantity = left.type.kind == ValueType.Kind.Quantity
        val matchesDenominator = isQuantity && left.type.dimension.isOneOf(right.type.rateDenominators())
        val matchesNumerator = isQuantity && left.type.dimension.isOneOf(right.type.rateNumerators())
        return when {
            matchesDenominator && matchesNumerator -> Outcome.Rejected(Reason.AmbiguousRate)
            matchesDenominator -> context.algebra.multiply(left, right)
            matchesNumerator -> context.algebra.divide(left, right)
            else -> Outcome.Rejected(Reason.IncompatibleUnits)
        }
    }

    private fun ValueType.rateDenominators(): List<Dimension> =
        denominators.ifEmpty { listOfNotNull(impliedRate?.denominator) }

    /** Empty if the type is not a rate. */
    private fun ValueType.rateNumerators(): List<Dimension> = when {
        denominators.isNotEmpty() -> numerators
        else -> listOfNotNull(impliedRate?.numerator)
    }

    private fun Dimension.isOneOf(parts: List<Dimension>): Boolean =
        parts.isNotEmpty() && (this in parts || this == parts.reduce(Dimension::times))
}
