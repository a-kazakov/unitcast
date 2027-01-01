package net.akazakov.unitcast.engine

import net.akazakov.unitcast.converter.Answer
import net.akazakov.unitcast.engine.ShownAnswer.Kind
import net.akazakov.unitcast.language.AnswerWords
import net.akazakov.unitcast.parser.core.Fraction
import net.akazakov.unitcast.parser.core.LocaleData
import net.akazakov.unitcast.parser.core.Span
import net.akazakov.unitcast.parser.core.language.UnitNames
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
import net.akazakov.unitcast.units.usual

/** Above this price in dollars, a currency is precious. */
private val preciousFrom = Fraction.of(100)
private val nowhere = Span(0, 0)

/** People use the number for an angle counted by pi as a plain number. */
private val UnitExpression.isCircular: Boolean
    get() = factors.size == 1 && factors.all { it.unit == UnitData.angles.circular && it.exponent == 1 }

/** Writes answers as text in one [locale]. */
internal class AnswerText(
    private val locale: LocaleData,
    private val printer: ParsedLinePrinter,
    private val words: AnswerWords,
    private val units: UnitText,
    private val symbols: LocalSymbols,
    clearNames: UnitNames,
    rates: ExchangeRates,
    /** The units of a query if this user types it, or `null` if it has no meaning. */
    private val unitsIn: (String) -> List<UnitExpression>?,
    /** The numbers of the same answers with many digits. */
    longNumbers: LongNumbers,
    private val exactAnswers: ExactAnswers,
) {
    private val longCopies = LongCopies(longNumbers, locale.decimalSeparator)
    private val numbers = NumberText(locale)
    private val complex = ScalarText(numbers)
    private val conversion = Conversion(rates)
    private val combinedText = CombinedText(numbers, units, clearNames) { text, units ->
        unitsIn(text)?.map(::measureOf) == units.map(::measureOf)
    }

    fun show(answer: Answer): ShownAnswer = when (answer) {
        is Answer.Quantity -> quantity(answer)
        is Answer.Combined -> combined(answer)
        is Answer.Number -> single(answer, Kind.Number, numbers.write(answer.value, Precision.Plain))
        is Answer.Unusual -> unusual(answer)
        is Answer.Polar -> ShownAnswer(Kind.Number, polar(answer))
        is Answer.Percent -> single(answer, Kind.Percent, numbers.write(answer.hundredths, Precision.Plain), "%")
        is Answer.Digits -> ungrouped(Kind.Digits, numbers.digits(answer.value, answer.radix))
        is Answer.LocalTime -> ShownAnswer(Kind.LocalTime, time(answer))
        is Answer.FromNow -> fromNow(answer)
        is Answer.Unix -> ungrouped(Kind.Unix, numbers.ungrouped(answer.seconds))
    }

    /** An [answer] that is one [number], maybe with a [unit]. */
    private fun single(answer: Answer, kind: Kind, number: WrittenNumber, unit: String = "", key: String? = null) =
        ShownAnswer(
            kind,
            number.text,
            unit,
            key,
            plain = PlainAnswer.of(number.plain, unit),
            long = { longCopies.of(answer, number.value) },
            isRounded = number.isRounded,
            exact = exactAnswers.of(answer, number.value)?.let { ExactAnswer(it.text, unit) },
        )

    /** A [number] without groups. */
    private fun ungrouped(kind: Kind, number: String) =
        ShownAnswer(kind, number, plain = PlainAnswer.of(number.withPlainMinus()))

    private fun quantity(answer: Answer.Quantity): ShownAnswer {
        val precision = if (answer.unit.isCircular) Precision.Plain else precisionOf(answer.unit)
        val number = numbers.write(answer.amount, precision, answer.step)
        return single(answer, Kind.Quantity, number, symbols.symbolOf(answer.unit, number.place), answer.unit.key())
    }

    private fun unusual(answer: Answer.Unusual): ShownAnswer {
        val unit = answer.unit ?: return ShownAnswer(Kind.Number, complex.text(answer.value))
        val number = complex.textBeforeUnit(answer.value)
        return ShownAnswer(Kind.Quantity, number, symbols.symbolOf(unit), unit.key())
    }

    private fun polar(answer: Answer.Polar): String {
        val size = numbers.format(answer.size, Precision.Quantity)
        val angle = numbers.format(answer.angle, Precision.Quantity)
        return "$size ∠ ${ShownAnswer(Kind.Quantity, angle, symbols.symbolOf(answer.unit)).text}"
    }

    private fun combined(answer: Answer.Combined): ShownAnswer {
        val sum = combinedText.write(answer)
        val units = keysOf(answer.parts.map { it.unit })
        val only = answer.parts.singleOrNull()?.let { numbers.write(it.number, Precision.Quantity) }
        return ShownAnswer(
            Kind.Combined,
            sum.text,
            units = units,
            numbers = sum.numbers,
            plain = sum.plain,
            long = only?.let { { longCopies.of(answer, it.value) } },
            isRounded = only?.isRounded == true,
        )
    }

    private fun fromNow(answer: Answer.FromNow): ShownAnswer {
        val number = numbers.write(answer.amount.absolute(), Precision.Quantity)
        val unit = answer.unit.key()
        val text = when (answer.amount.sign) {
            0 -> words.today
            1 -> words.ahead(unit, number.text, number.place)
            else -> words.passed(unit, number.text, number.place)
        }
        return ShownAnswer(Kind.FromNow, text)
    }

    /** The parsed line writes dates in the same way. */
    private fun time(answer: Answer.LocalTime): String {
        val time = answer.at.toLocalDateTime()
        val node = if (answer.isDay) DateValue(time.toLocalDate(), nowhere) else Moment(time, answer.zone, nowhere)
        return printer.print(node, locale).text
    }

    /**
     * What a [unit] measures, and how large it usually is. Two ways to write a unit have the same one.
     */
    private fun measureOf(unit: UnitExpression) = unit.dimension() to conversion.factorOf(unit.usual())

    private fun precisionOf(unit: UnitExpression): Precision {
        val currency = unit.factors.filter { it.exponent > 0 }.map { it.unit }.find(::isCurrency)
        val price = currency?.let { conversion.factorOf(UnitData.expression(it.id)) }
        return when {
            price == null -> Precision.Quantity
            price > preciousFrom -> Precision.PreciousMoney
            else -> Precision.Money
        }
    }
}
