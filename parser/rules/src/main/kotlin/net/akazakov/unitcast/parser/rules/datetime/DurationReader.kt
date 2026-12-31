package net.akazakov.unitcast.parser.rules.datetime

import net.akazakov.unitcast.parser.core.Fraction
import net.akazakov.unitcast.parser.core.Reason
import net.akazakov.unitcast.parser.core.Span
import net.akazakov.unitcast.parser.core.rule.LiteralMatch
import net.akazakov.unitcast.parser.core.rule.LiteralScope
import net.akazakov.unitcast.parser.core.rule.Operand
import net.akazakov.unitcast.parser.core.rule.Outcome
import net.akazakov.unitcast.parser.core.rule.ScopeMatch
import net.akazakov.unitcast.parser.core.rule.WrittenUnit
import net.akazakov.unitcast.parser.core.token.Token
import net.akazakov.unitcast.parser.core.token.inUnit
import java.math.BigDecimal

/** Reads durations that are written with colons. */
internal class DurationReader(private val scope: LiteralScope) {
    fun read(): List<LiteralMatch> {
        val clock = ClockReader(scope).read(scope.start)?.takeIf { it.isDuration }
        return if (clock == null) emptyList() else readWithUnit(clock) + listOfNotNull(readAlone(clock))
    }

    /** Digits with a colon where a time of day has no meaning. Before a divisor, as in a pace, they are short. */
    private fun readAlone(clock: ClockMatch): LiteralMatch? {
        val span = scope.span(scope.start, clock.digitsEnd)
        val algebra = scope.context.algebra
        return clock.duration(scope.context.moments.clock, isShort = isDivisorAt(clock.digitsEnd))?.let { numbers ->
            val sum = numbers.filter { (number) -> number.signum() > 0 }.ifEmpty { numbers.take(1) }
                .map { (number, unit) -> algebra.quantity(Operand.number(number, span), unit) }
                .reduce { sum, next -> sum.then { left -> next.then { right -> algebra.add(left, right) } } }
            LiteralMatch(clock.digitsEnd, sum, isLastResort = true)
        }
    }

    private fun isDivisorAt(index: Int): Boolean {
        val slash = (index + 1).takeIf { (scope.token(index) as? Token.Symbol)?.text == "/" }
        val divisor = scope.roleAt(index, DateTimeRule.per)?.end ?: slash
        return divisor != null && scope.unitsAt(divisor).firstOrNull()?.isDuration() == false
    }

    /**
     * Digits with a colon before a unit of duration are a number of it and its sixtieths, if its form does not say that
     * they are to be converted.
     */
    private fun readWithUnit(clock: ClockMatch): List<LiteralMatch> {
        val span = scope.span(scope.start, clock.digitsEnd)
        val isTarget = scope.roleAt(clock.digitsEnd, inUnit) != null
        val units = if (isTarget) emptyList() else scope.unitsAt(clock.digitsEnd)
        return units.mapNotNull { unit ->
            unit.toLiteral { written ->
                val sixtieths = clock.sixtieths
                when {
                    !written.startsWithDuration() -> null
                    sixtieths == null -> Outcome.Rejected(Reason.InvalidNumber)
                    else -> numberOf(sixtieths, span).then { scope.context.algebra.quantity(it, written) }
                }
            }
        }
    }

    private fun ScopeMatch<WrittenUnit>.isDuration(): Boolean =
        toLiteral { if (it.startsWithDuration()) Outcome.Rejected(Reason.Syntax) else null } != null

    private fun WrittenUnit.startsWithDuration(): Boolean {
        val first = expression.factors.first()
        return first.exponent == 1 && first.unit.dimension == scope.context.moments.duration
    }

    /** A decimal number if there is an exact one, and a division otherwise. */
    private fun numberOf(value: Fraction, span: Span): Outcome {
        val numerator = value.numerator.toBigDecimal()
        val denominator = value.denominator.toBigDecimal()
        val isDecimal = BigDecimal.TEN.pow(MAX_DECIMALS).remainder(denominator).signum() == 0
        return if (isDecimal) {
            Outcome.Accepted(Operand.number(numerator.divide(denominator), span))
        } else {
            scope.context.algebra.divide(Operand.number(numerator, span), Operand.number(denominator, span))
        }
    }

    private companion object {
        const val MAX_DECIMALS = 20
    }
}
