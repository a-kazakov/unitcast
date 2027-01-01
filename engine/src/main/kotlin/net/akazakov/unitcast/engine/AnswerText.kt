package net.akazakov.unitcast.engine

import net.akazakov.unitcast.converter.Answer
import net.akazakov.unitcast.engine.ShownAnswer.Kind
import net.akazakov.unitcast.evaluator.Scalar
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
import java.math.BigInteger

/** Above this price in dollars, a currency is precious. */
private val preciousFrom = Fraction.of(100)
private val nowhere = Span(0, 0)

/** Where the sign of a rounded answer stands that starts with a number. */
private fun startIf(isRounded: Boolean): Int? = if (isRounded) 0 else null

/** What a [unit] measures, and how large it usually is. Two ways to write a unit have the same one. */
private fun Conversion.measureOf(unit: UnitExpression) = unit.dimension() to factorOf(unit.usual())

/** People use the number of an angle that pi counts as a plain number. */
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
    private val rounding: Rounding,
) {
    private val longCopies = LongCopies(longNumbers, locale.decimalSeparator)
    private val numbers = NumberText(locale)
    private val complex = ScalarText(numbers)
    private val conversion = Conversion(rates)
    private val combinedText = CombinedText(numbers, units, clearNames) { text, units ->
        unitsIn(text)?.map(conversion::measureOf) == units.map(conversion::measureOf)
    }

    fun show(answer: Answer): ShownAnswer = when (answer) {
        is Answer.Quantity -> quantity(answer)

        is Answer.Combined -> combined(answer)

        is Answer.Number -> single(answer, Kind.Number, answer.value, numbers.write(answer.value, Precision.Plain))

        is Answer.Unusual -> unusual(answer)

        is Answer.Polar -> polar(answer)

        is Answer.Percent ->
            single(answer, Kind.Percent, answer.hundredths, numbers.write(answer.hundredths, Precision.Plain), "%")

        is Answer.Digits -> digits(answer)

        // The evaluator gives whole seconds, so all of it is visible.
        is Answer.LocalTime -> ShownAnswer(Kind.LocalTime, time(answer))

        is Answer.FromNow -> fromNow(answer)

        is Answer.Unix -> ungrouped(Kind.Unix, numbers.ungrouped(answer.seconds))
    }

    /** An [answer] that is one [number], maybe with a [unit]. This is its [value] without rounding. */
    private fun single(
        answer: Answer,
        kind: Kind,
        value: Fraction,
        number: WrittenNumber,
        unit: String = "",
        key: String? = null,
    ) = ShownAnswer(
        kind,
        number.text,
        unit,
        key,
        plain = PlainAnswer.of(number.plain, unit),
        long = { longCopies.of(answer, number.value) },
        roundedAt = startIf(rounding.hides(answer, value, number)),
        exact = exactAnswers.of(answer, number.value)?.let { ExactAnswer(it.text, unit) },
    )

    /** A [number] without groups. */
    private fun ungrouped(kind: Kind, number: String, isRounded: Boolean = false) =
        ShownAnswer(kind, number, plain = PlainAnswer.of(number.withPlainMinus()), roundedAt = startIf(isRounded))

    private fun digits(answer: Answer.Digits): ShownAnswer {
        val text = numbers.digits(answer.value, answer.radix)
        val places = text.substringAfter(locale.decimalSeparator, "").length
        val shown = answer.value * Fraction.of(answer.radix.toBigInteger().pow(places), BigInteger.ONE)
        return ungrouped(Kind.Digits, text, isRounded = shown.denominator != BigInteger.ONE)
    }

    private fun quantity(answer: Answer.Quantity): ShownAnswer {
        val precision = if (answer.unit.isCircular) Precision.Plain else precisionOf(answer.unit)
        val number = numbers.write(answer.amount, precision, answer.step)
        val symbol = symbols.symbolOf(answer.unit, number.place)
        return single(answer, Kind.Quantity, answer.amount, number, symbol, answer.unit.key())
    }

    private fun unusual(answer: Answer.Unusual): ShownAnswer {
        val parts = (answer.value as? Scalar.Finite)?.let { listOf(it.real, it.imaginary) }.orEmpty()
        val rounded = startIf(parts.any { rounding.hides(answer, it, numbers.write(it, Precision.Plain)) })
        val unit = answer.unit ?: return ShownAnswer(Kind.Number, complex.text(answer.value), roundedAt = rounded)
        val number = complex.textBeforeUnit(answer.value)
        return ShownAnswer(Kind.Quantity, number, symbols.symbolOf(unit), unit.key(), roundedAt = rounded)
    }

    /** Its numbers come from a root and an angle, so the arithmetic may have made an error, whatever the query is. */
    private fun polar(answer: Answer.Polar): ShownAnswer {
        val values = listOf(answer.size, answer.angle)
        val (size, angle) = values.map { numbers.write(it, Precision.Quantity) }
        val isRounded = values.zip(listOf(size, angle)).any { (value, number) ->
            rounding.differs(value, Fraction.of(number.value))
        }
        val text = "${size.text} ∠ ${amountText(angle.text, symbols.symbolOf(answer.unit))}"
        return ShownAnswer(Kind.Number, text, roundedAt = startIf(isRounded))
    }

    private fun combined(answer: Answer.Combined): ShownAnswer {
        val sum = combinedText.write(answer)
        val units = keysOf(answer.parts.map { it.unit })
        val part = answer.parts.singleOrNull()
        val only = part?.let { numbers.write(it.number, Precision.Quantity) }
        val isRounded = rounding.hides(answer.whole, answer.whole.amount, answer.sum) ||
            (only != null && rounding.hides(answer, part.number, only))
        return ShownAnswer(
            Kind.Combined,
            sum.text,
            units = units,
            numbers = sum.numbers,
            plain = sum.plain,
            long = only?.let { { longCopies.of(answer, it.value) } },
            roundedAt = startIf(isRounded),
            exact = only?.let { exactAnswers.of(answer, it.value) }?.let { form ->
                ExactAnswer(form.text, sum.text.substring(sum.numbers.single().end).trim())
            },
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
        // A phrase may say one or two without a number.
        val start = maxOf(0, text.indexOf(number.text))
        return ShownAnswer(
            Kind.FromNow,
            text,
            roundedAt = start.takeIf { rounding.hides(answer, answer.amount, number) },
        )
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
}
