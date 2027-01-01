package net.akazakov.unitcast.parser.rules.period

import net.akazakov.unitcast.parser.core.language.WordRole
import net.akazakov.unitcast.parser.core.rule.ContextRule
import net.akazakov.unitcast.parser.core.rule.LiteralMatch
import net.akazakov.unitcast.parser.core.rule.LiteralPart
import net.akazakov.unitcast.parser.core.rule.LiteralScope
import net.akazakov.unitcast.parser.core.rule.Operand
import net.akazakov.unitcast.parser.core.rule.Outcome
import net.akazakov.unitcast.parser.core.rule.RulePart
import net.akazakov.unitcast.parser.core.rule.ScopeMatch
import net.akazakov.unitcast.parser.core.rule.ValueType
import net.akazakov.unitcast.parser.core.rule.WordMatch
import net.akazakov.unitcast.parser.core.rule.WrittenUnit
import net.akazakov.unitcast.parser.core.token.Token
import net.akazakov.unitcast.parser.core.token.howMany
import net.akazakov.unitcast.parser.core.tree.DateValue
import java.math.BigDecimal
import java.time.LocalDate
import java.time.YearMonth

/**
 * The length of a year or a month of the calendar, roles `in`, `of`, `era` and `how-many-unit`.
 *
 * The whole query, or all that stands in parentheses, is a unit of duration, one of the words and a period:
 * `zorks in 2028`, `zorks in Sepa 2028`, also with a question for the number before it. With the question, the period
 * may also stand first: `2028 how-many zorks`. Only a conversion may follow, whose unit takes the place of the first
 * one.
 * A word that has both the question and the unit in it, role `how-many-unit`, asks the same behind a period.
 *
 * A period is a year of four digits, perhaps with `era` behind it or a unit of duration before it, or a month with or
 * without a year. Without one it is the current or the next such month. If the word for the era is also a unit, the
 * number has to be a year of our time, because otherwise so many of the units are meant.
 */
public object PeriodRule : ContextRule {
    private val within = WordRole("in")
    private val of = WordRole("of")
    private val to = WordRole("to")
    private val era = WordRole("era")
    private val howManyUnits = WordRole("how-many-unit")
    private val years = 1000..9999
    private val yearsOfOurTime = 1900..2100

    override val id: String = "period"

    override val parts: List<RulePart> = listOf(LiteralPart(setOf(within, of, to, era, howMany, howManyUnits), ::read))

    /** Two days, of which the last one is not in the period any more. */
    private class Period(val start: LocalDate, val end: LocalDate)

    private fun read(scope: LiteralScope): List<LiteralMatch> {
        val start = scope.start
        if (start > 0 && !scope.isSymbol(start - 1, "(")) return emptyList()
        val question = scope.roleAt(start, howMany)
        val unitFirst = scope.unitsAt(question?.end ?: start).mapNotNull { unit ->
            val word = scope.wordAt(unit.end)
            val period = (word ?: unit.end.takeIf { question != null })?.let { scope.periodAt(it) }
            period?.let { scope.length(it, unit, it.end) }
        }
        val period = scope.periodAt(scope.wordAt(start) ?: start)
        val asked = period?.let { scope.askedUnitsAt(it.end) }.orEmpty()
        return unitFirst + asked.mapNotNull { unit -> period?.let { scope.length(it, unit, unit.end) } }
    }

    private fun LiteralScope.askedUnitsAt(index: Int): List<ScopeMatch<WrittenUnit>> {
        val whole = roleAt(index, howManyUnits)?.let { word -> unitsAt(index).filter { it.end == word.end } }.orEmpty()
        return whole + roleAt(index, howMany)?.let { unitsAt(it.end) }.orEmpty()
    }

    private fun LiteralScope.isSymbol(index: Int, sign: String): Boolean =
        token(index).let { it is Token.Symbol && it.text == sign }

    private fun LiteralScope.wordAt(index: Int): Int? = (roleAt(index, within) ?: roleAt(index, of))?.end

    /** Whether a word and a unit at [index] convert what stands before them. */
    private fun LiteralScope.isConverted(index: Int): Boolean =
        (roleAt(index, within) ?: roleAt(index, to))?.let { unitsAt(it.end).isNotEmpty() } == true

    /** The [period] in the [unit], if nothing but a conversion goes on at [end] and the unit measures it. */
    private fun LiteralScope.length(period: WordMatch<Period>, unit: ScopeMatch<WrittenUnit>, end: Int): LiteralMatch? {
        val moments = context.moments
        val span = span(start, end)
        val (first, last) = listOf(period.value.start, period.value.end)
            .map { Operand(DateValue(it, span), ValueType.Day) }
        val isConverted = isConverted(end)
        return unit.takeIf { isConverted || token(end) is Token.End || isSymbol(end, ")") }?.toLiteral { shown ->
            val target = shown.toTarget()?.takeIf { shown.type.dimension == moments.duration }
            target?.let {
                val length = context.algebra.subtract(last, first)
                if (isConverted) length else length.then { days -> context.algebra.convert(days, it, span) }
            }
        }?.upTo(end)
    }

    private fun LiteralScope.periodAt(index: Int): WordMatch<Period>? {
        val year = namedYearAt(index)
        val month = monthAt(year?.end ?: index)
        return when {
            month != null -> {
                val yearAfter = if (year == null) yearAt(roleAt(month.end, of)?.end ?: month.end) else null
                val first = (year ?: yearAfter)?.let { YearMonth.of(it.value, month.value) } ?: nextMonth(month.value)
                WordMatch(yearAfter?.end ?: month.end, Period(first.atDay(1), first.plusMonths(1).atDay(1)))
            }

            year != null -> WordMatch(
                year.end,
                Period(LocalDate.ofYearDay(year.value, 1), LocalDate.ofYearDay(year.value + 1, 1)),
            )

            else -> null
        }
    }

    private fun LiteralScope.nextMonth(month: Int): YearMonth {
        val current = YearMonth.from(context.now)
        return if (month < current.monthValue) YearMonth.of(current.year + 1, month) else current.withMonth(month)
    }

    /** The year at [index], perhaps with a unit before it: `zorks in zorkage 2028`. */
    private fun LiteralScope.namedYearAt(index: Int): WordMatch<Int>? = yearAt(index) ?: unitNamesAt(index)
        .firstNotNullOfOrNull { unit ->
            val year = yearAt(unit.end)
            year?.takeIf { unit.toLiteral { oneOf(it) }?.outcome is Outcome.Accepted }
        }

    private fun LiteralScope.oneOf(unit: WrittenUnit): Outcome? =
        unit.takeIf { it.type.dimension == context.moments.duration }
            ?.let { context.algebra.quantity(Operand.number(BigDecimal.ONE, span(0, 1)), it) }

    private fun LiteralScope.yearAt(index: Int): WordMatch<Int>? {
        val number = (token(index) as? Token.Number)?.takeIf { it.isPlainInteger }?.text?.toIntOrNull()
        val word = roleAt(index + 1, era)
        val possible = if (word != null && unitsAt(index + 1).isNotEmpty()) yearsOfOurTime else years
        return number?.takeIf { it in possible }?.let { WordMatch(word?.end ?: (index + 1), it) }
    }
}
