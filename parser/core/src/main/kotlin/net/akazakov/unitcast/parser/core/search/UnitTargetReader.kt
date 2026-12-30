package net.akazakov.unitcast.parser.core.search

import net.akazakov.unitcast.parser.core.rule.ConversionPart
import net.akazakov.unitcast.parser.core.rule.ScopeMatch
import net.akazakov.unitcast.parser.core.rule.UnitJoinPart
import net.akazakov.unitcast.parser.core.rule.WrittenUnit
import net.akazakov.unitcast.parser.core.token.Token
import net.akazakov.unitcast.parser.core.tree.UnitExpression
import net.akazakov.unitcast.parser.core.tree.UnitFactor
import java.math.BigDecimal
import java.math.BigInteger

/** Reads units as the form of an answer. They may be for an amount, as in `blips/100 zorks`. */
internal class UnitTargetReader(
    private val state: SearchState,
    private val units: UnitReader,
    joins: List<UnitJoinPart>,
    conversions: List<ConversionPart>,
) {
    private val joins = UnitJoins(state, joins, conversions)

    fun targetsAt(start: Int): List<ScopeMatch<WrittenUnit>> =
        units.unitsAt(start).flatMap { listOf(it) + perAmount(it) }

    private fun perAmount(unit: ScopeMatch<WrittenUnit>): List<ScopeMatch<WrittenUnit>> {
        val index = joins.at(unit.end)?.takeIf { it.sign < 0 }?.end
        val count = index?.let(::countAt)
        val above = unit.value?.expression?.factors
        return if (index == null || count == null || above == null) {
            emptyList()
        } else {
            units.powers.at(index + 1).mapNotNull { amount ->
                amount.value?.expression?.factors?.singleOrNull()?.takeIf { it.exponent == 1 }?.let {
                    val divisor = UnitFactor(it.unit.times(count), exponent = -1, it.span)
                    val whole = WrittenUnit(UnitExpression(above + divisor), BigDecimal.ONE)
                    good(amount.end, whole, unit.evidence + amount.evidence)
                }
            }
        }
    }

    /** The whole number at [index], unless it is zero. */
    private fun countAt(index: Int): BigInteger? = (state.tokens[index] as? Token.Number)?.value
        ?.takeIf { it.signum() > 0 && it.stripTrailingZeros().scale() <= 0 }
        ?.toBigIntegerExact()
}
