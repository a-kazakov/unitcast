package net.akazakov.unitcast.engine

import net.akazakov.unitcast.language.localeOf
import net.akazakov.unitcast.units.ExchangeRates
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.math.BigDecimal
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

private val rates = ExchangeRates(LocalDate.of(2026, 12, 29), mapOf("EUR" to BigDecimal("1.23456789")))

class LongNumbersTest {
    private val engines = listOf("en", "es").associateWith { Engine(listOf(it, "en").distinct()) }

    private fun answer(query: String, language: String = "en"): ShownAnswer {
        val now = Instant.parse("2026-12-30T05:36:00Z")
        val request = Request(query, localeOf(language), now, ZoneId.of("America/Los_Angeles"), rates, Options(8))
        return (engines.getValue(language).answer(request) as Response.Answered).answers.first()
    }

    private fun precise(query: String, language: String = "en"): AnswerCopy? = answer(query, language).preciseCopy()

    private fun known(): Map<String, String> = checkNotNull(javaClass.getResource("/known-numbers.txt")).readText()
        .lines().filter { it.isNotEmpty() && !it.startsWith("#") }
        .associate { it.substringBeforeLast(" = ") to it.substringAfterLast(" = ") }

    @Test
    fun `a hundred digits are those of another source`() {
        val known = known()
        assertTrue(known.size > 30)
        known.forEach { (query, number) ->
            val copy = checkNotNull(precise(query)) { query }
            assertEquals(0, BigDecimal(number).compareTo(BigDecimal(copy.text)), "$query: ${copy.text}")
            assertEquals(100, copy.digits, query)
            assertEquals(100, BigDecimal(copy.text).precision(), query)
        }
    }

    @Test
    fun `a terminating decimal has all of its digits and no zeros`() {
        mapOf(
            "1 mile in km" to "1.609344",
            "1234567.891 m in km" to "1234.567891",
            "2^100" to "1.267650600228229401496703205376e30",
            "-12345/2^12" to "-3.013916015625",
            // Its sine has all digits only by rounding.
            "sin(30 deg) * 12345678901234.5678" to "6172839450617.2839",
            "sqrt(2)^2 * 1234567890123.4567" to "2469135780246.9134",
        ).forEach { (query, number) -> assertEquals(number, precise(query)?.text, query) }
        val factorial = precise("100!")!!
        assertEquals(134, factorial.digits)
        val product = (1..100).fold(BigDecimal.ONE) { product, next -> product * BigDecimal(next) }
        assertEquals(0, product.compareTo(BigDecimal(factorial.text)))
    }

    @Test
    fun `without more digits there is no such way`() {
        val short = listOf("2 + 2", "5000 m in km", "sin(30 deg)", "sin(pi)", "tan(45 deg)", "1/4 in %", "0.1 + 0.2")
        short.forEach { assertNull(precise(it), it) }
    }

    @Test
    fun `only an answer that is one number can have it`() {
        listOf("3 pm Seattle in London", "e^(i)", "1/0", "255/7 in hex", "now in unix", "176 cm in ft+in").forEach {
            assertFalse(answer(it).mayBePrecise, it)
            assertNull(precise(it), it)
        }
        assertTrue(answer("sqrt(2)").mayBePrecise)
        assertEquals("1.609344", precise("1 mile in km")?.text)
    }

    @Test
    fun `digits that cancel out are not lost`() {
        mapOf(
            "sin(1e-500) * 1e500 + 1" to "2",
            "(1 - cos(1e-200)) * 1e400 + 1" to "1.5",
            "ln(1 + 1e-400) * 1e400 + 1" to "2",
            "(sqrt(1 + 1e-400) - 1) * 1e400 + 1" to "1.5",
        ).forEach { (query, number) -> assertEquals(number, precise(query)?.text, query) }
    }

    @Test
    fun `a menu shows the beginning`() {
        val root = precise("sqrt(2)")!!
        assertEquals("1.414213562373095…", root.shown)
        assertEquals("1.414213562373095", root.text.take(root.shown.length - 1))
        assertEquals("1.928749847963917…e-22", precise("e^(-50)")!!.shown)
        // Only digits of the number, before the point too.
        assertEquals("14285714285714285…", precise("10^21/7")!!.shown)
        assertEquals("1234.567891", precise("1234567.891 m in km")!!.shown)
    }

    @Test
    fun `it is a number for other programs in the same locale`() {
        assertEquals("-1,414213562373095…", precise("-sqrt(2)", "es")!!.shown)
        assertEquals("1234,567891", precise("1234567,891 m in km", "es")!!.text)
        assertEquals(AnswerCopy.Way.Precise, precise("-sqrt(2)", "es")!!.way)
    }

    /** The screen rounds the same value. */
    @Test
    fun `it begins like the answer on the screen`() {
        val endless = listOf("sqrt(2)", "10 km in miles", "100 EUR in USD", "1/3 kg in lb", "tan(1)", "1 rad in deg")
        endless.forEach {
            val shown = BigDecimal(answer(it).copies.first().text)
            val error = (BigDecimal(precise(it)!!.text) - shown).abs()
            assertTrue(error <= shown.ulp(), "$it: $shown")
        }
    }
}
