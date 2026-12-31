package net.akazakov.unitcast.converter

import net.akazakov.unitcast.evaluator.Amount
import net.akazakov.unitcast.evaluator.Scalar
import net.akazakov.unitcast.parser.core.Fraction
import net.akazakov.unitcast.parser.core.catalog.Dimension
import net.akazakov.unitcast.parser.core.tree.NamedZone
import net.akazakov.unitcast.parser.core.tree.Target
import net.akazakov.unitcast.parser.core.tree.UnitExpression
import net.akazakov.unitcast.units.Conversion
import net.akazakov.unitcast.units.ExchangeRates
import net.akazakov.unitcast.units.UnitData
import net.akazakov.unitcast.units.compareTo
import net.akazakov.unitcast.units.dimension
import net.akazakov.unitcast.units.key
import net.akazakov.unitcast.units.toDecimal
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.math.BigDecimal
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

private val rates =
    ExchangeRates(
        LocalDate.of(2026, 12, 29),
        mapOf("EUR" to "0.8", "JPY" to "100", "GBP" to "0.5", "CNY" to "5", "CHF" to "2")
            .mapValues { BigDecimal(it.value) },
    )

class ConverterTest {
    private val converter = Converter(rates)
    private val conversion = Conversion(rates)

    @Test
    fun `an amount is shown in the other system first and never in its own unit`() {
        assertEquals("3.107 mile, 5468 yard, 5000 meter", written("5 kilometer", count = 3))
        assertEquals("8.047 kilometer, 8047 meter, 8800 yard", written("5 mile", count = 3))
        assertEquals("212 fahrenheit, 373.2 kelvin", written("100 celsius"))
    }

    @Test
    fun `a calculation is shown in its own unit first`() {
        assertEquals("8 kilometer, 4.971 mile, 8000 meter", calculated("8 kilometer", count = 3))
        assertEquals("100 USD, 80 EUR, 10000 JPY, 50 GBP, 500 CNY", calculated("100 USD"))
    }

    @Test
    fun `the unit that the query asks for is the only answer`() {
        assertEquals("0.001 kilometer", asked("0.001 kilometer"))
        assertEquals("1000 JPY", asked("1000 JPY"))
    }

    @Test
    fun `currencies keep their order, without the one in the query`() {
        assertEquals("100 USD, 10000 JPY, 50 GBP, 500 CNY", written("80 EUR"))
        assertEquals("1.25 USD, 1 EUR, 0.625 GBP, 6.25 CNY", written("125 JPY"))
    }

    @Test
    fun `numbers that read well come first and unreadable ones last`() {
        assertEquals("1000 milligram", written("1 gram", count = 1))
        assertEquals("0.000000002 second, 0.002 microsecond, 0.000002 millisecond", written("2 nanosecond", count = 3))
        assertEquals("2000 millisecond, 2000000 microsecond, 0.03333 minute", written("2 second", count = 3))
    }

    @Test
    fun `an amount that no unit makes readable is still shown`() {
        assertEquals("0.${"0".repeat(20)}1 nanometer", written("1e-30 meter", count = 1))
        assertEquals("1${"0".repeat(40)} meter", calculated("1e40 meter", count = 1))
        assertEquals("5 person", written("5 person"))
    }

    @Test
    fun `a favourite that converts is shown even if it is not in the usual list`() {
        assertEquals("CHF, EUR, JPY, GBP, CNY", unitsOf("20 USD", listOf("USD", "CHF", "gram")))
        assertEquals("nautical-mile", unitsOf("5 kilometer", listOf("nautical-mile")).substringBefore(','))
        // Of the same dimension, but people use it for other things: a torque is not an energy.
        assertFalse("newton-meter" in unitsOf("5 joule", listOf("newton-meter")))
        assertFalse("light-year" in unitsOf("5 kilometer", listOf("light-year")))
    }

    private fun unitsOf(text: String, favourites: List<String>): String =
        answers(amount(text, isWritten = true), favourites = favourites).joinToString { it.unit.key() }

    @Test
    fun `units that the user picks often go to the front, but not before the main unit`() {
        val favourites = listOf("yard", "centimeter", "gram", "light-year")

        assertEquals("5468 yard, 500000 centimeter, 3.107 mile", written("5 kilometer", 3, favourites))
        assertEquals("5 kilometer, 5468 yard, 500000 centimeter", calculated("5 kilometer", 3, favourites))
        assertEquals("5 kilometer", asked("5 kilometer", 3, favourites))
    }

    @Test
    fun `a family may hold inverse units`() {
        assertEquals("7.84 liter-per-100-km, 12.75 kilometer/liter", written("30 mile/gallon"))
        assertEquals("0 mile/gallon", calculated("0 mile/gallon").substringBefore(','))
    }

    @Test
    fun `a unit outside of the families belongs to the one with units like it`() {
        assertEquals("1012 meter^2, 1210 yard^2", written("1 rood", count = 2))
        assertEquals("5 liter-per-100-km, 47.04 mile/gallon", calculated("0.05 liter/kilometer", count = 2))
        assertEquals("4 joule/kilogram", calculated("4 joule/kilogram", count = 1))
        assertEquals("50 milligray, 5 rad", written("5 centigray", count = 2))
    }

    @Test
    fun `turns are counted, but not made up`() {
        assertEquals("1 hertz", written("60 revolution/minute", count = 1))
        assertEquals("120 revolution/minute", written("2 hertz", count = 1))
        assertEquals("5 hertz, 300 revolution/minute", calculated("5 beat/second", count = 3).substringAfter(", "))
        val frequency = with(UnitData.unit("hertz")) { Amount(scalar(5), dimension, null, null, false) }
        assertFalse("revolution" in answers(frequency).joinToString { show(it) })
    }

    @Test
    fun `zero is zero in every unit but a degree`() {
        assertEquals("0 mile, 0 light-year", written("0 kilometer", count = 2))
        assertEquals("32 fahrenheit, 273.2 kelvin", written("0 celsius"))
    }

    @Test
    fun `a compound unit is exchanged factor by factor`() {
        assertEquals(
            "10.76 USD/meter^2/month, 0.8 EUR/foot^2/month, 100 JPY/foot^2/month",
            written("1 USD/foot^2/month", count = 3),
        )
    }

    @Test
    fun `a result without any known unit is shown in the units of its dimension`() {
        val area = Amount(scalar(12), UnitData.unit("acre").dimension, null, null, isWritten = false)
        val odd = Amount(scalar(12), UnitData.expression("kilogram^2/meter").dimension(), null, null, false)

        assertEquals("12 meter^2", show(answers(area).first { it.unit.key() == "meter^2" }))
        assertEquals("12 kilogram^2/meter", answers(odd).joinToString { show(it) })
    }

    @Test
    fun `a local unit comes before the first that measures the same, unless the user uses another one`() {
        fun answers(text: String, favourites: List<String> = emptyList(), local: String = "CHF") =
            converter.answersTo(amount(text, isWritten = true), request(9, favourites, local = setOf(local)))
                .filterIsInstance<Answer.Quantity>().map { it.unit.key() }

        assertEquals(listOf("CHF", "USD", "JPY", "GBP", "CNY"), answers("80 EUR"))
        assertEquals(listOf("GBP", "USD", "JPY", "CNY"), answers("80 EUR", local = "GBP"))
        assertEquals(listOf("GBP", "CHF", "USD"), answers("80 EUR", listOf("GBP")).take(3))
        assertEquals("CHF/kilogram", answers("5 USD/kilogram").first())
        assertEquals(answers("5 kilometer", local = "EUR"), answers("5 kilometer"))
        val usual = startingUnits("*")
        assertEquals(listOf("CHF") + usual, startingUnits("*", setOf("CHF")))
        assertEquals(listOf("JPY") + (usual - "JPY"), startingUnits("*", setOf("JPY")))
    }

    @Test
    fun `a currency without a rate is left out`() {
        val onlyEuros = Converter(ExchangeRates(rates.date, mapOf("EUR" to BigDecimal("0.8"))))
        val shown = onlyEuros.answersTo(amount("5 USD", isWritten = true), request(5))

        assertEquals(listOf("EUR"), shown.map { (it as Answer.Quantity).unit.key() })
    }

    @Test
    fun `the list has as many answers as asked for, each once`() {
        listOf(1, 3, 50).forEach { count ->
            val keys = answers(amount("5 kilometer", isWritten = false), count).map { it.unit.key() }
            assertEquals(keys.distinct(), keys)
            assertTrue(keys.size == count || (count == 50 && keys.size > 5)) { "$count: $keys" }
        }
    }

    @Test
    fun `an amount also has a form in several units, if at least two of them are needed`() {
        val forms = mapOf(
            "90 minute" to "1 hour, 30 minute",
            "100000 second" to "1 day, 3 hour, 46 minute, 40 second",
            "31556952 second" to "52 week, 1 day, 5 hour, 49 minute, 12 second",
            "788645.678 second" to "1 week, 2 day, 3 hour, 4 minute, 5.678 second",
            "-5400 second" to "- 1 hour, 30 minute",
            // Rounded once, as a whole.
            "119.99999 second" to null,
            "3659.99999 second" to "1 hour, 1 minute",
            "61.00001 second" to "1 minute, 1.00001 second",
            "4.5 second" to null,
            "59.99999 second" to null,
            "0 second" to null,
            "2 week" to null,
            "999.5 week" to "999 week, 3 day, 12 hour",
            "1000.5 week" to null,
            "176 centimeter" to "5 foot, 9.29 inch",
            "30 centimeter" to null,
            "5 kilometer" to null,
            "75 kilogram" to "165 pound, 5.55 ounce",
            "500 kilogram" to null,
            "5 kilometer/hour" to null,
            "20 celsius" to null,
        )
        assertEquals(forms, forms.mapValues { (text) -> combinedFormOf(text) })
        val asked = with(amount("90 minute", isWritten = false)) { Amount(value, dimension, source, source, isWritten) }
        assertTrue(converter.answersTo(asked, request(9)).single() is Answer.Quantity)
    }

    private fun combinedFormOf(text: String): String? = converter.answersTo(amount(text, isWritten = false), request(9))
        .filterIsInstance<Answer.Combined>().singleOrNull()?.let(::show)

    private fun show(answer: Answer.Combined): String = (if (answer.isNegative) "- " else "") +
        answer.parts.joinToString { "${it.number.toDecimal(20).stripTrailingZeros().toPlainString()} ${it.unit.key()}" }

    @Test
    fun `several units are one answer, the largest unit first`() {
        val units = listOf("inch", "mile", "foot").map(UnitData::expression)
        val amount = with(amount("158406 inch", isWritten = true)) {
            Amount(value, dimension, source, Target.Units(units), isWritten)
        }
        val answer = converter.answersTo(amount, request(9)).single() as Answer.Combined

        assertEquals("2 mile, 2640 foot, 6 inch", show(answer))
    }

    @Test
    fun `numbers, percentages and digits have one answer`() {
        fun answer(source: Target?, target: Target?): Answer {
            val amount = Amount(Scalar.Finite(Fraction.of(1, 4)), Dimension.None, source, target, isWritten = false)
            return converter.answersTo(amount, request(5)).single()
        }

        assertEquals(Fraction.of(1, 4), (answer(null, null) as Answer.Number).value)
        assertEquals(Fraction.of(25), (answer(null, Target.Percent) as Answer.Percent).hundredths)
        assertEquals(Fraction.of(25), (answer(Target.Percent, null) as Answer.Percent).hundredths)
        assertEquals(16, (answer(null, Target.NumberBase(16)) as Answer.Digits).radix)
    }

    @Test
    fun `an infinite amount has one answer in the unit of the calculation, or in a usual one`() {
        fun answer(unit: String, target: String? = null): String {
            val forms = listOf(unit, target).map { form -> form?.let { Target.Unit(UnitData.expression(it)) } }
            val dimension = UnitData.expression(unit).dimension()
            val amount = Amount(Scalar.Infinite.Positive, dimension, forms[0], forms[1], isWritten = false)
            val answer = converter.answersTo(amount, request(5)).single() as Answer.Unusual
            assertEquals(Scalar.Infinite.Positive, answer.value)
            return checkNotNull(answer.unit).key()
        }

        assertEquals("kilometer/hour", answer("kilometer/hour"))
        assertEquals("fahrenheit", answer("celsius", "fahrenheit"))
        assertEquals("second", answer("gigabyte*second/megabit"))
    }

    @Test
    fun `a complex number is also shown in its polar form, in the unit of angles that the user likes`() {
        fun polar(favourites: List<String>): Answer.Polar {
            val number = Scalar.Finite(Fraction.Zero, Fraction.of(-2))
            val amount = Amount(number, Dimension.None, null, null, isWritten = false)
            val (first, second) = converter.answersTo(amount, request(5, favourites))
            assertEquals(number, (first as Answer.Unusual).value)
            return second as Answer.Polar
        }

        assertEquals(Fraction.of(2), polar(emptyList()).size)
        assertEquals(Fraction.of(-90), polar(listOf("meter")).angle)
        assertEquals("degree", polar(emptyList()).unit.key())
        assertEquals("radian", polar(listOf("radian", "degree")).unit.key())
    }

    private fun written(text: String, count: Int = 9, favourites: List<String> = emptyList()): String =
        answers(amount(text, isWritten = true), count, favourites).joinToString { show(it) }

    private fun calculated(text: String, count: Int = 9, favourites: List<String> = emptyList()): String =
        answers(amount(text, isWritten = false), count, favourites).joinToString { show(it) }

    private fun asked(text: String, count: Int = 9, favourites: List<String> = emptyList()): String {
        val amount = with(amount(text, isWritten = true)) { Amount(value, dimension, source, source, isWritten) }
        return answers(amount, count, favourites).joinToString { show(it) }
    }

    private fun scalar(number: Int): Scalar = Scalar.Finite(Fraction.of(number))

    /** What the evaluator would make of `5 kilometer`. */
    private fun amount(text: String, isWritten: Boolean): Amount {
        val unit = UnitData.expression(text.substringAfter(' '))
        val number = Fraction.of(BigDecimal(text.substringBefore(' ')))
        val value = number * checkNotNull(conversion.factorOf(unit)) + conversion.zeroOf(unit)
        return Amount(Scalar.Finite(value), unit.dimension(), Target.Unit(unit), null, isWritten)
    }

    private fun answers(amount: Amount, count: Int = 9, favourites: List<String> = emptyList()): List<Answer.Quantity> {
        val written = listOfNotNull((amount.source as? Target.Unit)?.expression)
        return converter.answersTo(amount, request(count, favourites, written)).filterIsInstance<Answer.Quantity>()
    }

    /** The first of the [favourites] is the one that the user uses most. */
    private fun request(
        count: Int,
        favourites: List<String> = emptyList(),
        written: List<UnitExpression> = emptyList(),
        local: Set<String> = emptySet(),
    ): AnswerRequest {
        val scores = favourites.withIndex().associate { (index, unit) -> unit to (favourites.size - index).toDouble() }
        val here = NamedZone(ZoneId.of("UTC"), "UTC")
        return AnswerRequest(count, scores, written, Instant.EPOCH, here, local = local)
    }

    private fun show(answer: Answer.Quantity): String {
        val number = answer.amount.toDecimal(4).stripTrailingZeros().toPlainString()
        return "$number ${answer.unit.key()}"
    }
}
