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

private val defaultNow = Instant.parse("2026-12-30T05:36:00Z")

/** The history of a user who uses these [units], the first one most. */
private fun usesOf(vararg units: String): Map<String, Double> =
    units.withIndex().associate { (index, unit) -> unit to (units.size - index).toDouble() }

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
        assertEquals("500,000 cm", answered("5 km", Options(3, favourites = usesOf("centimeter"))).answers.first().text)
    }

    @Test
    fun `a target is the only answer`() {
        assertEquals(listOf("1.25 USD"), texts("1 EUR in usd"))
        assertEquals(listOf("8.04672 km"), texts("5 miles km"))
        assertEquals(listOf("1798608960"), texts("now in unix"))
        assertEquals(listOf("December 30, 2026, 5:36 am UTC"), texts("now in UTC"))
    }

    @Test
    fun `a clock with 24 hours is everywhere, and its line gives the same answers`() {
        val locale = LocaleData("US", '.', ',', DateOrder.MonthFirst, is24Hour = true)
        val lines = mapOf(
            "6 pm UTC in Tokyo" to "18:00 UTC → Tokyo",
            "12:05 am" to "0:05 Pacific",
            "noon" to "12:00 Pacific",
            "11:59:30 pm" to "23:59:30 Pacific",
        )
        lines.forEach { (query, line) ->
            val response = answer(query, locale = locale) as Response.Answered

            assertEquals(line, response.parsed.text.substringAfter("2026, "))
            val times = response.answers.map { it.text }
            assertTrue(times.none { " am " in it || " pm " in it }) { "$times" }
            assertEquals(
                times,
                (answer(response.parsed.text, locale = locale) as Response.Answered).answers.map { it.text },
            )
        }
        assertEquals("December 30, 2026, 5:36 UTC", answer("now in UTC", locale = locale).main())
        assertEquals(texts("6 pm UTC"), texts("18:00 UTC"), "both can be typed on any clock")
    }

    @Test
    fun `a fraction of a second is nowhere`() {
        val response = answered("December 30, 2026, 9:06:46.816181 am UTC")

        assertEquals("December 30, 2026, 9:06:46 am UTC", response.parsed.text)
        assertEquals("December 30, 2026, 9:06:46 am UTC", response.answers[1].text)
        assertEquals("1798621606", response.answers.last().text)
        assertEquals(listOf("1798608960"), texts("now in unix", Instant.parse("2026-12-30T05:36:00.999Z")))
        assertEquals("December 29, 2026, 9:36 pm Pacific", texts("now + 0.4 s").first())
    }

    @Test
    fun `nautical miles are the second reading of nm`() {
        val word = answered("20 nm").alternatives.single()
        val other = word.options.first { it != word.selected }

        assertEquals("20 nanometers", answered("20 nm").parsed.text)
        assertEquals(
            "20 nautical miles",
            answered("20 nm", Options(1, choices = listOf(ReadingChoice(word.span, other)))).parsed.text,
        )
    }

    @Test
    fun `the parsed line states what the value relies on`() {
        listOf(
            "20 EUR/mo" to "20 EUR/30.436875 days",
            "3 months in days" to "91.310625 days → days",
            "2.5 usd/h * 1 year" to "2.5 USD/hour × 365.2425 days",
            "usd/day in usd/mo" to "1 USD/day → USD/month (30.436875 days)",
            "(20 EUR + 10 usd)/mo eur/mo" to "(20 EUR + 10 USD)/30.436875 days → EUR/month (30.436875 days)",
            "10 USD / 1 year" to "10 USD/365.2425 days",
            "sqrt(2) months" to "(sqrt(2) × 30.436875) days",
            "Jan 31 + 1 month" to "January 31, 2027 + 1 month",
            "Jan 31 + 1.5 months" to "January 31, 2027 + (1 month + 15.2184375 days)",
            "Jan 31 + 1/52 year" to "January 31, 2027 + (91.310625 ÷ 13) days",
            "Jan 31 + (0.5 month + 0.5 month)" to "January 31, 2027 + (0.5 months + 0.5 months)",
            "Jan 31 - 3 * 0.5 month" to "January 31, 2027 − (1 month + 15.2184375 days)",
            "Jan 31 + (1.5 months + 2 days)" to "January 31, 2027 + (1 month + 17.2184375 days)",
            "log(100)" to "log10(100)",
            "stdev(1, 2)" to "sample stdev(1, 2)",
            "asin(1)" to "asin(1) radians",
        ).forEach { (query, line) ->
            assertEquals(line, answered(query).parsed.text)
            assertEquals(line, answered(line).parsed.text)
            if (query.startsWith("Jan")) assertEquals(texts(query), texts(line))
        }
        assertEquals("20.00 EUR/mo", texts("20 EUR/mo + 0 EUR/mo").first())
    }

    @Test
    fun `a rate of one dimension is not a plain number`() {
        assertEquals("60 g", texts("(10 g + 2 g)/kg in 5 kg").first())
        assertEquals("10.5 h", texts("1 hour 30 min per day in 7 days").first())
    }

    @Test
    fun `a letter after the degrees is the scale`() {
        listOf("100 degrees F", "100 ° F", "100 deg F").forEach { assertEquals("37.78 °C", texts(it).first()) }
        assertEquals("212 °F", texts("100 degrees C").first())
    }

    @Test
    fun `an average length has the decimal separator of the locale`() {
        val germany = LocaleData("DE", ',', '.', DateOrder.DayFirst)
        val line = "20 EUR/30,436875 days → USD/month (30,436875 days)"

        listOf("20 EUR/mo in usd/mo", line).forEach { query ->
            assertEquals(line, (answer(query, locale = germany) as Response.Answered).parsed.text)
        }
    }

    @Test
    fun `a sum of several currencies is in the first of them`() {
        assertEquals("28.00 EUR/mo", texts("(20 EUR + 10 USD)/mo").first())
        assertEquals("28.00 EUR", texts("20 EUR + 10 USD").first())
        assertEquals("35.00 USD", texts("10 USD + 20 EUR").first())
        assertEquals("36.00 EUR", texts("20 EUR + 25 CAD").first())
    }

    @Test
    fun `an inverse function returns an angle`() {
        assertEquals(listOf("90°"), texts("asin(1) deg"))
        assertEquals(listOf("30"), texts("round(asin(0.5) * 180 / pi)"))
    }

    @Test
    fun `favourites decide between the readings that fit, and unknown ones are ignored`() {
        val nautical = Options(5, favourites = usesOf("no-such-unit", "nautical-mile", "nanometer"))
        val tiny = Options(5, favourites = usesOf("nanometer", "nautical-mile"))

        assertEquals("20 nanometers", answered("20 nm").parsed.text)
        assertEquals("20 nautical miles", answered("20 nm", nautical).parsed.text)
        assertEquals(listOf("nautical-mile"), answered("20 nm", nautical).units)
        assertEquals("20 nanometers", answered("20 nm", tiny).parsed.text)
    }

    @Test
    fun `the units of the query are stronger than favourites`() {
        val fluid = Options(5, favourites = usesOf("fluid-ounce"))

        assertEquals("8 US fluid ounces", answered("8 oz", fluid).parsed.text)
        assertEquals("8 ounces → grams", answered("8 oz in g", fluid).parsed.text)
    }

    @Test
    fun `a unit without a numerator is a unit too`() {
        val used = answered("(20 EUR + 10 USD)/mo").units
        val options = Options(5, favourites = usesOf(*used.toTypedArray()))

        assertTrue("/month" in used, "$used")
        assertFalse(answered("5 km", options).convertsTo("/month"))
        assertFalse(answered("5 km", options).convertsTo("no-such-unit"))
        assertEquals("/month", answered("50 ${engine.wordFor("/month", request("", options))?.text}").units.single())
    }

    @Test
    fun `a ratio is no angle`() {
        val used = answered("1 year * 2 h/day in hours").units + "hour/day"
        val answers = answered("90 degrees", Options(5, favourites = usesOf(*used.toTypedArray()))).answers

        assertFalse(answers.any { "/" in it.unit }, "$answers")
    }

    @Test
    fun `an answer names the units of the query`() {
        assertEquals(listOf("kilometer", "mile"), answered("5 km + 3 mi + 1 km").units)
        assertEquals(listOf("USD/hour", "EUR/hour"), answered("\$20/h in EUR/h").units)
        assertEquals(emptyList<String>(), answered("2 + 2").units)
    }

    @Test
    fun `an amount without a target converts to the other units of its dimension`() {
        val amount = answered("50 CAD")

        assertTrue(amount.convertsTo("USD"))
        assertFalse(amount.convertsTo("CAD"), "already there")
        assertFalse(amount.convertsTo("mile"))
        assertTrue(answered("5 km + 3 mi").convertsTo("foot"))
        listOf("50 CAD in USD", "2 + 2", "now").forEach { assertFalse(answered(it).convertsTo("EUR"), it) }
    }

    @Test
    fun `a unit is typed by its short name unless that means another one`() {
        fun word(key: String, vararg favourites: String) =
            engine.wordFor(key, request("", Options(1, favourites = usesOf(*favourites))))?.text

        listOf(
            "CAD" to "CAD",
            "inch" to "in",
            "mile" to "mi",
            "kilometer" to "km",
            "pound" to "lb",
            "fahrenheit" to "°F",
            "mile/hour" to "mph",
            "meter^2" to "m²",
            "USD/hour" to "USD/h",
        ).forEach { (key, name) -> assertEquals(name, word(key)) }
        assertEquals("nm", word("nanometer"))
        assertEquals("nanometers", word("nanometer", "nautical-mile", "nanometer"))
        assertEquals(null, word("no-such-unit"))
    }

    @Test
    fun `the word of a unit is a target after an amount of its kind`() {
        val amounts = listOf("5 ft" to "inch", "20 USD" to "CAD", "20 lb" to "ounce", "3 h" to "minute") +
            listOf("20 mph" to "kilometer/hour", "50 CAD/h" to "USD/hour", "20 °C" to "fahrenheit")
        amounts.forEach { (amount, key) ->
            val word = engine.targetsAmong(sequenceOf(key), request(amount, Options(1))).single()
            assertTrue(answered(amount).convertsTo(key), amount)
            assertEquals(listOf(key), answered("$amount ${word.text}").answers.map { it.key }, "$amount ${word.text}")
        }
    }

    @Test
    fun `a word with two roles is the unit if it ends the query and fits`() {
        listOf(
            "5 ft in" to "5 feet → inches",
            "2 m in" to "2 meters → inches",
            "5 ft 3 in in" to "5 feet + 3 inches → inches",
            "5 ft in cm" to "5 feet → centimeters",
        ).forEach { (query, line) -> assertEquals(line, answered(query).parsed.text) }
        listOf("5 kg in", "10 pounds in", "40 Nm in").forEach {
            assertEquals(Reason.Incomplete, (answer(it) as Response.NotUnderstood).error.reason, it)
        }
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
        listOf("5 USD", "10 EUR / 2 USD", "20% off (5 USD + 1 EUR)", "(5 km + 2 km)/EUR").forEach {
            assertTrue(
                answered(it).usesRates,
                it,
            )
        }
        listOf("5 km", "2 + 2", "now", "sqrt(5)", "20%").forEach { assertFalse(answered(it).usesRates, it) }
    }

    @Test
    fun `every kind of answer has its own text`() {
        assertEquals(Kind.Quantity to "1 day", main("24 h in days"))
        assertEquals(Kind.Quantity to "90°", main("90 deg in degrees"))
        assertEquals(Kind.Quantity to "300¢", main("3 dollars in cents"))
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

    private fun texts(text: String, now: Instant = defaultNow): List<String> =
        (answer(text, now = now) as Response.Answered).answers.map { it.text }

    private fun answer(
        text: String,
        options: Options = Options(5),
        locale: LocaleData = enUs,
        now: Instant = defaultNow,
    ): Response = engine.answer(request(text, options, locale, now))

    private fun request(text: String, options: Options, locale: LocaleData = enUs, now: Instant = defaultNow) =
        Request(text, locale, now, ZoneId.of("America/Los_Angeles"), rates, options)
}
