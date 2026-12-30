package net.akazakov.unitcast.engine

import net.akazakov.unitcast.engine.ShownAnswer.Kind
import net.akazakov.unitcast.evaluator.EvaluationError
import net.akazakov.unitcast.language.english.enUs
import net.akazakov.unitcast.parser.core.DateOrder
import net.akazakov.unitcast.parser.core.LocaleData
import net.akazakov.unitcast.parser.core.ReadingChoice
import net.akazakov.unitcast.parser.core.Reason
import net.akazakov.unitcast.parser.core.Span
import net.akazakov.unitcast.units.ExchangeRates
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.math.BigDecimal
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

private val rates =
    ExchangeRates(LocalDate.of(2026, 12, 29), mapOf("EUR" to BigDecimal("0.8"), "CAD" to BigDecimal("1.25")))

class EngineTest {
    private val engine = Engine()

    @Test
    fun `an answer comes with the parsed line and its spans`() {
        val response = answered("8 oz in liters")

        assertEquals("8 US fluid ounces → liters", response.parsed.text)
        assertEquals("0.24 L", response.answers.first().text)
        assertEquals("liter", response.answers.first().key)
        assertTrue(response.parsed.segments.any { it.source == Span(2, 4) })
    }

    @Test
    fun `another reading of a word can be chosen`() {
        val word = answered("8 oz").alternatives.single()
        val other = word.options.first { it != word.selected }
        val response = answered("8 oz", Options(1, choices = listOf(ReadingChoice(word.span, other))))

        assertEquals("8 ounces", answered("8 oz").parsed.text)
        assertEquals("8 US fluid ounces", response.parsed.text)
        assertEquals(Span(2, 4), word.span)
    }

    @Test
    fun `a dollar is the one of the region`() {
        val canada = LocaleData("CA", '.', ',', DateOrder.DayFirst)

        assertEquals("100.00 USD", answer("$100 in USD").main())
        assertEquals("80.00 USD", answer("$100 in USD", locale = canada).main())
        assertEquals("80.00 USD", answer("100 dollars in USD", locale = canada).main())
        assertEquals("100.00 USD", answer("100 US dollars in USD", locale = canada).main())
    }

    @Test
    fun `the number of answers and the favourites are up to the caller`() {
        assertEquals(1, answered("5 km", Options(1)).answers.size)
        assertEquals("500,000 cm", answered("5 km", Options(3, favourites = listOf("centimeter"))).answers.first().text)
    }

    @Test
    fun `errors have a type and a place`() {
        val unknown = answer("5 kilometters") as Response.NotUnderstood
        val impossible = answer("2 + 1/0") as Response.NotComputable
        val withoutRate = answer("5 GBP") as Response.NotComputable

        assertEquals(Reason.UnknownWord, unknown.error.reason)
        assertEquals(Span(2, 13), unknown.error.span)
        assertEquals(EvaluationError(EvaluationError.Reason.DivisionByZero, Span(4, 7)), impossible.error)
        assertEquals("2 + 1 ÷ 0", impossible.parsed.text)
        assertEquals(EvaluationError.Reason.MissingRate, withoutRate.error.reason)
    }

    @Test
    fun `rates matter whenever there is money`() {
        listOf("5 USD", "10 EUR / 2 USD", "20% off (5 USD + 1 EUR)").forEach { assertTrue(answered(it).usesRates, it) }
        listOf("5 km", "2 + 2", "now", "sqrt(5)", "20%").forEach { assertFalse(answered(it).usesRates, it) }
    }

    @Test
    fun `every kind of answer has its own text`() {
        assertEquals(Kind.Quantity to "1 day", main("24 h in days"))
        assertEquals(Kind.Quantity to "90°", main("90 deg in degrees"))
        assertEquals(Kind.Quantity to "300 ¢", main("3 dollars in cents"))
        assertEquals(Kind.Number to "1,000", main("10^3"))
        assertEquals(Kind.Percent to "50%", main("1/2 in percent"))
        assertEquals(Kind.Digits to "1010", main("10 in binary"))
        assertEquals(Kind.Unix to "1798608960", main("now in unix"))
        assertEquals(Kind.LocalTime to "December 30, 2026", main("tomorrow"))
        assertEquals(
            listOf("December 30, 2026", "December 30, 2026, 8:00 am UTC", "+1 day", "1798617600"),
            answered("tomorrow").answers.map { it.text },
        )
        assertEquals("−2 h", answered("2 hours ago").answers[2].text)
    }

    private fun main(text: String): Pair<Kind, String> = answered(text).answers.first().let { it.kind to it.text }

    private fun answered(text: String, options: Options = Options(5)) = answer(text, options) as Response.Answered

    private fun Response.main(): String = (this as Response.Answered).answers.first().text

    private fun answer(text: String, options: Options = Options(5), locale: LocaleData = enUs): Response {
        val now = Instant.parse("2026-12-30T05:36:00Z")
        return engine.answer(Request(text, locale, now, ZoneId.of("America/Los_Angeles"), rates, options))
    }
}
