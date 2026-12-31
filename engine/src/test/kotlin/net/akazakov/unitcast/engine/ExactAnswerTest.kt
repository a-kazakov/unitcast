package net.akazakov.unitcast.engine

import net.akazakov.unitcast.language.localeOf
import net.akazakov.unitcast.units.ExchangeRates
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.math.BigDecimal
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

class ExactAnswerTest {
    private val engines = listOf("en", "de").associateWith { Engine(listOf(it, "en").distinct()) }
    private val rates = ExchangeRates(LocalDate.of(2026, 12, 29), mapOf("EUR" to BigDecimal("0.7")))

    private fun answer(query: String, language: String = "en"): ShownAnswer {
        val now = Instant.parse("2026-12-30T05:36:00Z")
        val request = Request(query, localeOf(language), now, ZoneId.of("America/Los_Angeles"), rates, Options(8))
        return (engines.getValue(language).answer(request) as Response.Answered).answers.first()
    }

    private fun assertExact(vararg forms: Pair<String, String?>) =
        forms.forEach { (query, form) -> assertEquals(form, answer(query).exact?.text, query) }

    private fun assertNone(vararg queries: String) = assertExact(*queries.map { it to null }.toTypedArray())

    @Test
    fun `a rounded answer has its exact form`() = assertExact(
        "cos(30 deg)" to "√3/2",
        "sin(45 deg)" to "√2/2",
        "tan(60 deg)" to "√3",
        "sqrt(8)" to "2√2",
        "1/3 + 1/2" to "5/6",
        "atan(1) in radians" to "π/4 rad",
        "acos(1/2) in radians" to "π/3 rad",
    )

    @Test
    fun `it is written as people write it`() = assertExact(
        "-cos(30 deg)" to "−√3/2",
        "1/sqrt(2)" to "√2/2",
        "cbrt(16)" to "2∛2",
        "sqrt(sqrt(8))" to "∜8",
        "tau/2" to "π",
        "pi^2/6 * 2" to "π²/3",
        "acos(-1/2) in rad" to "2π/3 rad",
        // One divisor for the sum if its parts have the same one.
        "phi^2" to "(3 + √5)/2",
        "sin(18 deg)" to "(√5 − 1)/4",
        "cos(15 deg)" to "(√6 + √2)/4",
        "tan(15 deg)" to "2 − √3",
        "asin(1/2) + 1" to "1 + π/6",
        "1 + pi/2 - 1/3" to "2/3 + π/2",
    )

    @Test
    fun `units that cancel out and percents have exact values too`() = assertExact(
        "2 h / 7 min" to "120/7",
        "10% * 1/3" to "1/30",
        "30 deg + 15 deg in rad" to "π/4 rad",
        "sin(1 deg * 60)" to "√3/2",
    )

    @Test
    fun `an answer without rounding has no other form`() =
        assertNone("0.1 + 0.2", "10/4", "1/3 + 1/6", "sqrt(2)^2", "sin(30 deg)", "round(10/3)", "tan(90 deg)")

    @Test
    fun `a form that repeats the query is left out`() = assertNone(
        "100/7", "355/113", "22/7", "-1/3", "2pi/3", "2pi^2", "sqrt(3)/2", "(1 + sqrt(5))/2", "sqrt(2)", "pi",
        "355/113 - pi", "2/3 * 1", "45 deg in rad",
    )

    @Test
    fun `a number that is only close to a known one has none`() = assertNone(
        "0.8660254038 * 1",
        "0.866025403784438646763723 * 1",
        "cos(30.0000001 deg)",
        "cos(29.999999999999 deg)",
        "acos(0.5000000001) in rad",
        "sin(1)",
        "sin(1)^2 + cos(1)^2 + 1/3",
        "e/2",
        "ln(2)/2",
    )

    @Test
    fun `a decimal exponent is a root of a huge degree and has none`() {
        assertNone("2^0.3333333333", "10^0.3010299957", "2^0.001", "pi^0.3333333333", "2^(1/97) * 3^(1/89) * 5^(1/83)")
        assertExact("(2^(1/6))^3" to "√2")
    }

    @Test
    fun `a long form is left out`() = assertNone(
        "1000/7 * 3",
        "1/1001 + 1/3",
        "sqrt(1001) * 2",
        "sqrt(2) + sqrt(3) + sqrt(5)",
        "2^(1/5)",
        "pi^4 * 2",
        "3/(2 * pi) * 5",
        "10^300/7",
    )

    @Test
    fun `only pure numbers and angles have one`() = assertNone(
        "5 ft / 3",
        "$10 / 3",
        "1/3 cup + 1/4 cup",
        "2 * 1/3 in %",
        "sqrt(-8)",
        "255/7 in hex",
        "3 pm + 1/3 h",
    )

    @Test
    fun `it is the same in all languages`() {
        val exact = answer("1/3 + sqrt(8)", "de").exact
        assertEquals("1/3 + 2√2", exact?.text)
    }

    @Test
    fun `no copy contains it`() {
        val answer = answer("cos(30 deg)")
        assertEquals("0.8660254038", answer.text)
        assertEquals("0.8660254038", answer.copies.first().text)
        assertTrue((answer.copies + answer.preciseCopy()!!).none { '√' in it.text })
    }
}
