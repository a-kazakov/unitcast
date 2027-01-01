package net.akazakov.unitcast.parser.rules.at

import net.akazakov.unitcast.parser.core.Reason
import net.akazakov.unitcast.parser.core.catalog.Dimension
import net.akazakov.unitcast.parser.core.language.WordRole
import net.akazakov.unitcast.parser.core.rule.ContextRule
import net.akazakov.unitcast.parser.core.rule.InfixPart
import net.akazakov.unitcast.parser.core.rule.Level
import net.akazakov.unitcast.parser.core.rule.LiteralMatch
import net.akazakov.unitcast.parser.core.rule.LiteralPart
import net.akazakov.unitcast.parser.core.rule.LiteralScope
import net.akazakov.unitcast.parser.core.rule.Operand
import net.akazakov.unitcast.parser.core.rule.Outcome
import net.akazakov.unitcast.parser.core.rule.RateSide
import net.akazakov.unitcast.parser.core.rule.RuleContext
import net.akazakov.unitcast.parser.core.rule.RulePart
import net.akazakov.unitcast.parser.core.rule.Trigger
import net.akazakov.unitcast.parser.core.rule.ValueType
import net.akazakov.unitcast.parser.core.rule.isRateFor
import net.akazakov.unitcast.parser.core.rule.isRateOf
import net.akazakov.unitcast.parser.core.rule.isWholeRateFor
import net.akazakov.unitcast.parser.core.rule.perUnitOf
import net.akazakov.unitcast.parser.core.rule.sideOf
import net.akazakov.unitcast.parser.core.rule.spread
import net.akazakov.unitcast.parser.core.tree.DateValue
import net.akazakov.unitcast.parser.core.tree.Moment
import net.akazakov.unitcast.parser.core.tree.Quantity
import net.akazakov.unitcast.parser.core.tree.TimeOfDay

/**
 * The word `at` and its sign, role `at`. In some languages a word stands behind the rate instead, role `at-after`.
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
 * | both | as for the side that is written in the same unit, the denominator first, or else incompatible |
 * | neither, but a factor of the left side does | the same with this factor |
 * | neither | incompatible |
 *
 * A side of a rate matches with one of its written parts or with all of them together. A unit that implies a
 * rate, but is not written as one, is a rate too. A quantity that is not written as a rate and
 * does not match is for one of the unit on the left, or for one if there is no unit; a reading that matches goes
 * first. A right side without a unit is incompatible.
 *
 * The rate may go first: `5 bloops/zork at 3 zorks`, as in the languages where the word stands behind the rate. At the
 * beginning of the query the word may stand before it: `at 5 bloops/zork 3 zorks`, `at 5 bloops/zork for 3 zorks`.
 *
 * The rate may be for an amount: `at 5 bloops / 3 blips`. The word takes the factor on its left, or the whole sum if
 * only that has the right dimension.
 */
public object AtRule : ContextRule {
    private val at = WordRole("at")
    private val lasting = WordRole("for")

    override val id: String = "at"

    override val parts: List<RulePart> =
        listOf(
            InfixPart(Trigger.Word(at), Level.Join, right = Level.Power) { context, left, right ->
                joinDayAndTime(context, left, right)
            },
            wholeRate(Level.Product),
            wholeRate(Level.Conversion),
            rate(Level.Product, Level.Phrase),
            rate(Level.Conversion, Level.Sum),
            rate(Level.Product, Level.Phrase, Trigger.Postposed(WordRole("at-after"))),
            LiteralPart(setOf(at), ::readRateFirst),
        )

    private fun readRateFirst(scope: LiteralScope): List<LiteralMatch> {
        val word = (if (scope.start == 0) scope.roleAt(0, at) else null) ?: return emptyList()
        return scope.expressionsAt(word.end).flatMap { rate ->
            val start = scope.roleAt(rate.end, lasting)?.end ?: rate.end
            scope.expressionsAt(start).mapNotNull { amount ->
                rate.toLiteral(amount) { one, other -> applyRateFirst(scope.context, one, other) }
            }
        }.filter { it.outcome is Outcome.Accepted }
    }

    private fun wholeRate(level: Level): RulePart =
        InfixPart(Trigger.Word(at), level, right = Level.Product, isWhole = true, combine = ::applyWholeRate)

    private fun rate(level: Level, right: Level, trigger: Trigger = Trigger.Word(at)): RulePart =
        InfixPart(trigger, level, right) { context, left, amount ->
            applyRateFirst(context, left, amount) ?: run {
                val outcome = applyRate(context, left, amount)
                if (amount.isRate) outcome else outcome.asFallback()
            }
        }

    /** A rate before the amount that it is for. */
    private fun applyRateFirst(context: RuleContext, rate: Operand, amount: Operand): Outcome? =
        if (!amount.isRate && (rate.isRateFor(amount) || rate.isRateOf(amount))) {
            context.algebra.spread(rate, amount)
        } else {
            null
        }

    private fun joinDayAndTime(context: RuleContext, left: Operand, right: Operand): Outcome? {
        val day = left.node as? DateValue
        val time = right.node as? TimeOfDay
        return if (day == null || time == null) {
            null
        } else {
            val span = day.span.union(time.span)
            val moment = Moment(day.date.atTime(time.time), time.zone ?: context.here, span, time.isShifted)
            Outcome.Accepted(Operand(moment, ValueType.Moment, chain = listOf(left, right)))
        }
    }

    /** A rate that goes on after its first unit, such as `5 zorks / 3 blips`, is one rate. */
    private fun applyWholeRate(context: RuleContext, left: Operand, right: Operand): Outcome? {
        val isRate = right.isWholeRateFor(left) && matchingSides(left, right).isNotEmpty()
        return if (isRate) applyRate(context, left, right) else null
    }

    private fun applyRate(context: RuleContext, left: Operand, right: Operand): Outcome {
        val sides = matchingSides(left, right)
        val side = if (sides.size > 1 && !left.type.isPlain) left.sideOf(right) else sides.lastOrNull()
        return when {
            right.type.isMoment || (right.type.isPlain && !right.isRate) -> null
            side == RateSide.Above -> context.algebra.divide(left, right)
            side == RateSide.Below && right.isRate -> context.algebra.multiply(left, right)
            left.isRate || right.type.denominators.isNotEmpty() -> null
            else -> applyAmount(context, left, right)?.asFallback()
        } ?: Outcome.Rejected(Reason.IncompatibleUnits)
    }

    /** An [amount] for each one on the left; the total is of the same type. */
    private fun applyAmount(context: RuleContext, left: Operand, amount: Operand): Outcome? = with(context.algebra) {
        if (left.type.isPlain) {
            multiply(left, amount)
        } else {
            perUnitOf(left, amount)?.then { multiply(left, it) }?.then {
                // An angle of a function for one unit is a quantity, as the line says.
                Outcome.Accepted(if (amount.type.kind == ValueType.Kind.Angle) it else Operand(it.node, amount.type))
            }
        }
    }
}

/** The sides of the [rate] with the dimension of [left] or a factor of it, first a factor if [left] is a rate. */
private fun matchingSides(left: Operand, rate: Operand): List<RateSide> {
    val above = rate.type.rateNumerators()
    val below = rate.type.rateDenominators()
    val whole = sidesOf(above, below) { left.type.dimension.isOneOf(it) }
    val factors = sidesOf(above, below) { left.type.numerators.any(it::contains) }
    return if (left.type.denominators.isEmpty()) whole.ifEmpty { factors } else factors.ifEmpty { whole }
}

private fun sidesOf(
    above: List<Dimension>,
    below: List<Dimension>,
    isMatch: (List<Dimension>) -> Boolean,
): List<RateSide> = listOfNotNull(RateSide.Above.takeIf { isMatch(above) }, RateSide.Below.takeIf { isMatch(below) })

private val Operand.isRate: Boolean get() = type.denominators.isNotEmpty() || type.impliedRate != null

/** An amount that is not a rate is for one. */
private fun ValueType.rateDenominators(): List<Dimension> =
    denominators.ifEmpty { listOf(impliedRate?.denominator ?: Dimension.None) }

private fun ValueType.rateNumerators(): List<Dimension> = when {
    denominators.isNotEmpty() -> numerators
    else -> listOf(impliedRate?.numerator ?: dimension)
}

private fun Dimension.isOneOf(parts: List<Dimension>): Boolean =
    parts.isNotEmpty() && (this in parts || this == parts.reduce(Dimension::times))
