package net.akazakov.unitcast.engine

import net.akazakov.unitcast.language.localeOf
import net.akazakov.unitcast.units.ExchangeRates
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import java.math.BigDecimal
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/** The full names of the units in the parsed line. */
class ParsedNamesTest {
    private val rates = ExchangeRates(LocalDate.of(2026, 12, 29), mapOf("EUR" to BigDecimal("0.8")))

    private fun parsed(query: String, language: String = "en"): String {
        val now = Instant.parse("2026-12-30T05:36:00Z")
        val request = Request(query, localeOf(language), now, ZoneId.of("America/Los_Angeles"), rates, Options(8))
        val engine = Engine(listOf(language, "en").distinct())
        return (engine.answer(request) as Response.Answered).parsed.text
    }

    @Test
    fun `the names have the form for their number`() {
        assertEquals("3.79 liters", parsed("3.79 L"))
        assertEquals("1 liter", parsed("1 L"))
        assertEquals("0.26 US gallons", parsed("0.26 US gal"))
        assertEquals("27.78 meters/second", parsed("27.78 m/s"))
        assertEquals("1,5 Stunden", parsed("1,5 h", "de"))
        assertEquals("3,5 kilómetros", parsed("3,5 km", "es"))
        assertEquals("21 كيلومترًا", parsed("21 كم", "ar"))
        // The code of a currency is its name.
        assertEquals("1250 USD", parsed("1250 USD"))
    }

    @Test
    fun `the Croatian name of a unit goes by the last digit, also behind the decimal point`() {
        assertEquals("21 kilometar", parsed("21 km", "hr"))
        assertEquals("22 kilometra", parsed("22 km", "hr"))
        assertEquals("3,2 kilometra", parsed("3,2 km", "hr"))
        assertEquals("3,5 kilometara", parsed("3,5 km", "hr"))
    }
}
