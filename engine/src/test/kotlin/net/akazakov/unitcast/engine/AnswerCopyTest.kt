package net.akazakov.unitcast.engine

import net.akazakov.unitcast.engine.AnswerCopy.Way
import net.akazakov.unitcast.language.localeOf
import net.akazakov.unitcast.parser.core.DateOrder
import net.akazakov.unitcast.parser.core.LocaleData
import net.akazakov.unitcast.units.ExchangeRates
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.math.BigDecimal
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

private val rates = ExchangeRates(LocalDate.of(2026, 12, 29), mapOf("EUR" to BigDecimal("0.8")))

class AnswerCopyTest {
    private val engines = listOf("de", "en", "ko")
        .associateWith { Engine(listOf(it, "en").distinct()) }

    /** The ways to copy the main answer to [query], in their order. */
    private fun copies(query: String, language: String = "en", locale: LocaleData = localeOf(language)) =
        answers(query, language, locale).first().copies.map { it.way to it.text }

    private fun answers(query: String, language: String, locale: LocaleData): List<ShownAnswer> {
        val now = Instant.parse("2026-12-30T05:36:00Z")
        val request = Request(query, locale, now, ZoneId.of("America/Los_Angeles"), rates, Options(8))
        return (engines.getValue(language).answer(request) as Response.Answered).answers
    }

    @Test
    fun `an amount is its number, the number with its unit, or what the screen shows`() {
        assertEquals(
            listOf(
                Way.Number to "1234.57",
                Way.WithUnits to "1234.57 km",
                Way.Formatted to "1,234.57 km",
            ),
            copies("1234567.891 m in km"),
        )
        assertEquals(
            listOf(
                Way.Number to "1234,57",
                Way.WithUnits to "1234,57 km",
                Way.Formatted to "1.234,57 km",
            ),
            copies("1234567,891 m in km", "de"),
        )
        assertEquals("1234.57", copies("1234567.891 m in km", "ko").first().second)
    }

    @Test
    fun `no way repeats another one`() {
        assertEquals(
            listOf(Way.Number to "5", Way.WithUnits to "5 km"),
            copies("5000 m in km"),
        )
        assertEquals(listOf(Way.Number to "1234.5", Way.Formatted to "1,234.5"), copies("1234 + 0.5"))
        assertEquals(listOf(Way.Number to "4"), copies("2 + 2"))
        assertEquals(listOf(Way.Number to "1798608960"), copies("now in unix"))
        assertEquals(listOf(Way.Number to "ff"), copies("255 in hex"))
        assertEquals(listOf(Way.Number to "25", Way.WithUnits to "25%"), copies("1/4 in %"))
    }

    @Test
    fun `whatever separates the groups is not copied`() {
        listOf('.' to ',', '.' to '’', ',' to '\u202f', ',' to '\u00a0', ',' to '.', '.' to null).forEach {
            val locale = LocaleData("XX", it.first, it.second, DateOrder.DayFirst)
            val copies = copies("5 miles in cm", locale = locale)
            assertEquals(Way.Number to "804672", copies.first())
            assertEquals(Way.WithUnits to "804672 cm", copies[1])
            val group = it.second ?: return@forEach assertEquals(2, copies.size)
            assertEquals(Way.Formatted to "804${group}672 cm", copies[2])
        }
    }

    @Test
    fun `a negative number has the minus of the keyboard`() {
        assertEquals(
            listOf(
                Way.Number to "-1234.57",
                Way.WithUnits to "-1234.57 km",
                Way.Formatted to "−1,234.57 km",
            ),
            copies("-1234567.891 m in km"),
        )
        // A different minus alone is not another way.
        assertEquals(
            listOf(Way.Number to "-5", Way.WithUnits to "-5 km"),
            copies("-5000 m in km"),
        )
        assertEquals(listOf(Way.Number to "-4"), copies("2 - 6"))
    }

    @Test
    fun `a power of ten is what a spreadsheet reads`() {
        assertEquals(
            listOf(Way.Number to "1e33", Way.WithUnits to "1e33 g"),
            copies("1e30 kg in g"),
        )
        val small = copies("1.602176634e-16 J in kJ").first().second
        assertEquals("1.60218e-19", small)
        assertEquals(0, BigDecimal("0.000000000000000000160218").compareTo(BigDecimal(small)))
        assertEquals("1,60218e-19", copies("1,602176634e-16 J in kJ", "de").first().second)
    }

    @Test
    fun `money and rates`() {
        assertEquals(
            listOf(Way.Number to "1250.00", Way.WithUnits to "1250.00 USD", Way.Formatted to "1,250.00 USD"),
            copies("1000 EUR in USD"),
        )
        val month = "310 USD/month in USD/day"
        // Like the symbol, the name of a day is the same after a slash.
        assertEquals(listOf(Way.Number to "10.33", Way.WithUnits to "10.33 USD/day"), copies(month))
        assertEquals("10,33", copies(month, "de").first().second)
        assertEquals("10.33", copies(month, "ko").first().second)
    }

    @Test
    fun `an amount in several units is copied as a whole`() {
        assertEquals(
            listOf(Way.WithUnits to "5 ft 9.29 in"),
            copies("176 cm in ft+in"),
        )
        assertEquals(Way.WithUnits to "-5 ft 9.29 in", copies("-176 cm in ft+in").first())
        assertEquals("5 ft 9,29 in", copies("176 cm in ft+in", "de").first().second)
        assertEquals(
            listOf(
                Way.WithUnits to "16404 ft 2.39 in",
                Way.Formatted to "16,404 ft 2.39 in",
            ),
            copies("5 km in ft+in"),
        )
        // Only one of the units is left.
        assertEquals(
            listOf(
                Way.Number to "5280",
                Way.WithUnits to "5280 ft",
                Way.Formatted to "5,280 ft",
            ),
            copies("1 mile in ft+in"),
        )
    }

    @Test
    fun `an answer that does not represent a number is copied as it is`() {
        listOf("jan 5", "e^(i*pi/2) * 2000", "1/0", "(3 + 4i) km").forEach { query ->
            listOf("en", "de", "ko").forEach { language ->
                val answer = answers(query, language, localeOf(language)).first()
                assertEquals(listOf(Way.Formatted to answer.text), answer.copies.map { it.way to it.text })
            }
        }
    }

    @Test
    fun `every answer has a way, and none copies the meaning of the target`() {
        listOf("8 oz", "176 cm", "100 eur in dollars", "3 pm Portland", "100000 km", "1 year in months").forEach {
            answers(it, "en", enUs).forEach { answer ->
                assertTrue(answer.copies.isNotEmpty(), answer.label)
                assertTrue(answer.copies.none { copy -> "(" in copy.text && copy.text != answer.text }, answer.label)
                assertEquals(answer.copies.size, answer.copies.distinctBy { copy -> copy.text }.size, answer.label)
            }
        }
    }
}
