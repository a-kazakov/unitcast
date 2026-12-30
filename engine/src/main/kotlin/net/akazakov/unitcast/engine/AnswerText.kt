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
import net.akazakov.unitcast.units.dimension
import net.akazakov.unitcast.units.key

/** Above this price in dollars, a currency is precious. */
private val preciousFrom = Fraction.of(100)
private val nowhere = Span(0, 0)

/** People use the number of an angle that pi counts as a plain number. */
private val UnitExpression.isCircular: Boolean
    get() = factors.size == 1 && factors.all { it.unit == UnitData.catalog.angles.circular && it.exponent == 1 }

/** Writes answers as text in one [locale]. */
internal class AnswerText(
    private val locale: LocaleData,
    private val printer: ParsedLinePrinter,
    rates: ExchangeRates,
    /** The units of a query if this user types it, or `null` if it has no meaning. */
    private val unitsIn: (String) -> List<UnitExpression>?,
) {
    private val numbers = NumberText(locale)
    private val complex = ScalarText(numbers)
    private val conversion = Conversion(rates)
    private val dividedText = DividedText(numbers, ::precisionOf) { text, units ->
        unitsIn(text)?.map(::measureOf) == units.map(::measureOf)
    }

    fun show(answer: Answer): ShownAnswer = when (answer) {
        is Answer.Quantity -> quantity(answer)
        is Answer.Combined -> ShownAnswer(Kind.Combined, combined(answer), units = answer.parts.map { it.unit.id })
        is Answer.Divided -> divided(answer)
        is Answer.Number -> ShownAnswer(Kind.Number, numbers.format(answer.value, Precision.Plain))
        is Answer.Unusual -> unusual(answer)
        is Answer.Polar -> ShownAnswer(Kind.Number, polar(answer))
        is Answer.Percent -> ShownAnswer(Kind.Percent, numbers.format(answer.hundredths, Precision.Plain), unit = "%")
        is Answer.Digits -> ShownAnswer(Kind.Digits, numbers.digits(answer.value, answer.radix))
        is Answer.LocalTime -> ShownAnswer(Kind.LocalTime, time(answer))
        is Answer.FromNow -> fromNow(answer)
        is Answer.Unix -> ShownAnswer(Kind.Unix, numbers.ungrouped(answer.seconds))
    }

    private fun quantity(answer: Answer.Quantity): ShownAnswer {
        val precision = if (answer.unit.isCircular) Precision.Plain else precisionOf(answer.unit)
        val number = numbers.format(answer.amount, precision, answer.step)
        return ShownAnswer(Kind.Quantity, number, unitText(answer.unit, isPlural = number != ONE), answer.unit.key())
    }

    private fun unusual(answer: Answer.Unusual): ShownAnswer {
        val unit = answer.unit ?: return ShownAnswer(Kind.Number, complex.text(answer.value))
        val number = complex.textBeforeUnit(answer.value)
        return ShownAnswer(Kind.Quantity, number, unitText(unit, isPlural = true), unit.key())
    }

    private fun polar(answer: Answer.Polar): String {
        val size = numbers.format(answer.size, Precision.Quantity)
        val angle = numbers.format(answer.angle, Precision.Quantity)
        return "$size ∠ ${ShownAnswer(Kind.Quantity, angle, unitText(answer.unit, isPlural = true)).text}"
    }

    /** Without spaces and groups of digits, so that it can be typed. */
    private fun combined(answer: Answer.Combined): String =
        answer.parts.joinToString("", prefix = if (answer.isNegative) "$MINUS" else "") {
            numbers.ungrouped(it.number) + it.symbol
        }

    private fun divided(answer: Answer.Divided): ShownAnswer =
        ShownAnswer(Kind.Combined, dividedText.write(answer), units = answer.units.map { it.unit.key() })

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

    /** What a [unit] measures, and how large it is. Two ways to write a unit have the same one. */
    private fun measureOf(unit: UnitExpression) = unit.dimension() to conversion.factorOf(unit)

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
