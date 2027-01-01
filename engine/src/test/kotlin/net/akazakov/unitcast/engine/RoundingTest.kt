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

private val rates = ExchangeRates(LocalDate.of(2026, 12, 29), mapOf("EUR" to BigDecimal("1.23456789")))

class RoundingTest {
    private val engine = Engine(listOf("en"))

    private fun answers(query: String): List<ShownAnswer> {
        val now = Instant.parse("2026-12-30T05:36:00Z")
        val request = Request(query, localeOf("en"), now, ZoneId.of("America/Los_Angeles"), rates, Options(8))
        return (engine.answer(request) as Response.Answered).answers
    }

    /** The main answer with the sign where it belongs. */
    private fun shown(query: String): String = answers(query).first().marked()

    private fun ShownAnswer.marked(): String = roundedAt?.let { text.replaceRange(it, it, "≈") } ?: text

    @Test
    fun `a number with more digits than the screen shows is rounded`() {
        mapOf(
            "sqrt(2)" to "≈1.414213562",
            "cos(30 deg)" to "≈0.8660254038",
            "1/3" to "≈0.3333333333",
            "-1/3" to "≈−0.3333333333",
            "1/3 in %" to "≈33.33333333%",
            "1 mile in km" to "≈1.61 km",
            "1/16 mile in km" to "0.100584 km",
            "5 m in cm" to "500 cm",
            "5 m in ft" to "≈16.4 ft",
            "20 EUR in USD" to "≈16.20 USD",
            "20 USD in USD" to "20.00 USD",
            "2^200" to "≈1.606938044e60",
            "10^30 m in km" to "1e27 km",
            "1 + 1e-35" to "≈1",
        ).forEach { (query, text) -> assertEquals(text, shown(query), query) }
    }

    @Test
    fun `an error of the arithmetic is not a rounding`() {
        mapOf(
            "sqrt(2)^2" to "2",
            "sin(30 deg)" to "0.5",
            "0.1 + 0.2" to "0.3",
            "log(100)" to "2",
            "sin(pi)" to "0",
            "sin(0.3)^2 + cos(0.3)^2" to "1",
            "e^(ln(5))" to "5",
            "sqrt(2)^2 m in cm" to "200 cm",
            "sqrt(2)^2 ft in ft+in" to "2 ft",
            "ceil(log(16)/log(2))" to "4",
            "180 deg in turns" to "0.5 turns",
            // The function of the machine hides the digits here.
            "cos(1e-10)" to "≈1",
        ).forEach { (query, text) -> assertEquals(text, shown(query), query) }
    }

    @Test
    fun `an amount in several units is rounded as a whole`() {
        mapOf(
            "5 m in ft+in" to "≈16 ft 4.85 in",
            "5.25 ft in ft+in" to "5 ft 3 in",
            "1 mile in ft+in" to "5,280 ft",
            // The inches round to zero, or add up to one more foot.
            "1.0001234567 ft in ft+in" to "≈1 ft",
            "5.9999999 ft in ft+in" to "≈6 ft",
            "1/7 in in ft+in" to "≈0.14 in",
            "-5 m in ft+in" to "≈−16 ft 4.85 in",
        ).forEach { (query, text) -> assertEquals(text, shown(query), query) }
        assertTrue(answers("176 cm").single { it.kind == ShownAnswer.Kind.Combined }.roundedAt == 0)
    }

    @Test
    fun `everything else follows the same rule`() {
        mapOf(
            "e^(i)" to "≈0.5403023059 + 0.8414709848i",
            "3 + 4i" to "3 + 4i",
            "e^(i*pi/2)" to "i",
            "(3 + 4i) km" to "(3 + 4i) km",
            "(1/3 + 4i) km" to "≈(0.3333333333 + 4i) km",
            "1/3 in hex" to "≈0.555555555555",
            "255.5 in hex" to "ff.8",
            "1/0" to "∞",
            "3 pm Seattle in London" to "December 29, 2026, 11:00 pm London, United Kingdom",
            "now in unix" to "1798608960",
        ).forEach { (query, text) -> assertEquals(text, shown(query), query) }
        val polar = answers("1 + 2i")[1]
        assertEquals(0, polar.roundedAt, polar.text)
        assertEquals(null, answers("3i")[1].roundedAt)
        // In a phrase, the sign comes before the number.
        val phrase = answers("3:01 pm tomorrow").single { it.kind == ShownAnswer.Kind.FromNow }
        assertEquals("in ≈17.42 h", phrase.marked())
    }

    @Test
    fun `no copy contains the sign`() {
        listOf("sqrt(2)", "5 m in ft", "5 m in ft+in", "1/3 in hex").forEach { query ->
            val answer = answers(query).first()
            assertTrue((answer.copies + answer.preciseCopies()).none { '≈' in it.text }, query)
        }
    }
}
