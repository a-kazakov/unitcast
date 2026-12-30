package net.akazakov.unitcast.engine

import net.akazakov.unitcast.converter.Answer
import net.akazakov.unitcast.engine.ShownAnswer.Kind
import net.akazakov.unitcast.parser.core.Fraction
import net.akazakov.unitcast.parser.core.LocaleData
import net.akazakov.unitcast.parser.core.Span
import net.akazakov.unitcast.parser.core.print.ParsedLinePrinter
import net.akazakov.unitcast.parser.core.tree.DateValue
import net.akazakov.unitcast.parser.core.tree.Moment
import net.akazakov.unitcast.parser.core.tree.UnitExpression
import net.akazakov.unitcast.units.Conversion
import net.akazakov.unitcast.units.ExchangeRates
import net.akazakov.unitcast.units.UnitData
import net.akazakov.unitcast.units.absolute
import net.akazakov.unitcast.units.compareTo
import net.akazakov.unitcast.units.key

/** Above this price in dollars, a currency is precious. */
private val preciousFrom = Fraction.of(100)
private val nowhere = Span(0, 0)

/** An inverse trigonometric function returns the angle of the catalog, which people use as a number. */
private val UnitExpression.isRadian: Boolean
    get() = factors.size == 1 && factors.all { it.unit == UnitData.catalog.angle && it.exponent == 1 }

/** Writes answers as text in one [locale]. */
internal class AnswerText(
    private val locale: LocaleData,
    private val printer: ParsedLinePrinter,
    rates: ExchangeRates,
) {
    private val numbers = NumberText(locale)
    private val conversion = Conversion(rates)

    fun show(answer: Answer): ShownAnswer = when (answer) {
        is Answer.Quantity -> quantity(answer)
        is Answer.Combined -> ShownAnswer(Kind.Combined, combined(answer), units = answer.parts.map { it.unit.id })
        is Answer.Number -> ShownAnswer(Kind.Number, numbers.format(answer.value, Precision.Plain))
        is Answer.Percent -> ShownAnswer(Kind.Percent, numbers.format(answer.hundredths, Precision.Plain), unit = "%")
        is Answer.Digits -> ShownAnswer(Kind.Digits, numbers.digits(answer.value, answer.radix))
        is Answer.LocalTime -> ShownAnswer(Kind.LocalTime, time(answer))
        is Answer.FromNow -> fromNow(answer)
        is Answer.Unix -> ShownAnswer(Kind.Unix, numbers.ungrouped(answer.seconds))
    }

    private fun quantity(answer: Answer.Quantity): ShownAnswer {
        val precision = if (answer.unit.isRadian) Precision.Plain else precisionOf(answer.unit)
        val number = numbers.format(answer.amount, precision)
        return ShownAnswer(Kind.Quantity, number, unitText(answer.unit, isPlural = number != ONE), answer.unit.key())
    }

    /** Without spaces and groups of digits, so that it can be typed. */
    private fun combined(answer: Answer.Combined): String =
        answer.parts.joinToString("", prefix = if (answer.isNegative) "$MINUS" else "") {
            numbers.ungrouped(it.number) + it.symbol
        }

    private fun fromNow(answer: Answer.FromNow): ShownAnswer {
        val number = numbers.format(answer.amount.absolute(), Precision.Quantity)
        val sign = if (answer.amount.sign > 0) '+' else MINUS
        return ShownAnswer(Kind.FromNow, sign + number, unitText(answer.unit, isPlural = number != ONE))
    }

    /** The parsed line writes dates in the same way. */
    private fun time(answer: Answer.LocalTime): String {
        val time = answer.at.toLocalDateTime()
        val node = if (answer.isDay) DateValue(time.toLocalDate(), nowhere) else Moment(time, answer.zone, nowhere)
        return printer.print(node, locale).text
    }

    private fun precisionOf(unit: UnitExpression): Precision {
        val currency = unit.factors.filter { it.exponent > 0 }.map { it.unit }.find(::isCurrency)
        val price = currency?.let { conversion.factorOf(UnitData.expression(it.id)) }
        return when {
            price == null -> Precision.Quantity
            price > preciousFrom -> Precision.PreciousMoney
            else -> Precision.Money
        }
    }

    private companion object {
        const val ONE = "1"
    }
}
