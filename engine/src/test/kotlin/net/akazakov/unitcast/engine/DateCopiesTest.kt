package net.akazakov.unitcast.engine

import net.akazakov.unitcast.engine.AnswerCopy.Way
import net.akazakov.unitcast.language.localeOf
import net.akazakov.unitcast.units.ExchangeRates
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import java.math.BigDecimal
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

class DateCopiesTest {
    private val engines = listOf("en", "ar").associateWith { Engine(listOf(it, "en").distinct()) }
    private val rates = ExchangeRates(LocalDate.of(2026, 12, 29), mapOf("EUR" to BigDecimal("0.8")))

    private fun answers(query: String, language: String): List<ShownAnswer> {
        val now = Instant.parse("2026-12-30T05:36:00Z")
        val request = Request(query, localeOf(language), now, ZoneId.of("America/Los_Angeles"), rates, Options(8))
        return (engines.getValue(language).answer(request) as Response.Answered).answers
    }

    /** The ways to copy the main answer, without the first one, which is the text on the screen. */
    private fun copies(query: String, language: String = "en"): List<Pair<Way, String>> {
        val answer = answers(query, language).first()
        assertEquals(Way.Formatted to answer.text, answer.copies.first().let { it.way to it.text })
        return answer.copies.drop(1).map { it.way to it.text }
    }

    @Test
    fun `a moment has its offset, UTC and Unix time`() {
        val expected = listOf(
            Way.Iso to "2026-12-31T04:50:00+09:00",
            Way.IsoUtc to "2026-12-30T19:50:00Z",
            Way.Unix to "1798660200",
        )
        assertEquals(expected, copies("dec 30 2026 19:50 UTC in Tokyo"))
        assertEquals(expected, copies("dec 30 2026 19:50 UTC in Tokyo", "ar"))
    }

    @Test
    fun `offsets with half an hour, in summer, and before 1970`() {
        assertEquals("2026-12-31T01:20:00+05:30", copies("dec 30 2026 19:50 UTC in Mumbai").first().second)
        assertEquals("2026-07-04T08:00:00-04:00", copies("jul 4 2026 12:00 UTC in New York").first().second)
        assertEquals("2026-01-04T07:00:00-05:00", copies("jan 4 2026 12:00 UTC in New York").first().second)
        assertEquals(
            listOf(
                Way.Iso to "1960-07-01T08:00:00-04:00",
                Way.IsoUtc to "1960-07-01T12:00:00Z",
                Way.Unix to "-299851200",
            ),
            copies("jul 1 1960 12:00 UTC in New York"),
        )
        // The offset of the local time there had seconds, for which the standard has no form.
        assertEquals(listOf(Way.IsoUtc, Way.Unix), copies("jan 1 1850 12:00 UTC in New York").map { it.first })
    }

    @Test
    fun `a moment in UTC has one line for it`() {
        assertEquals(
            listOf(Way.Iso to "2026-12-30T19:50:00Z", Way.Unix to "1798660200"),
            copies("dec 30 2026 19:50 UTC in UTC"),
        )
    }

    @Test
    fun `a date has no time, and a duration or Unix time none of this`() {
        val answers = answers("jan 5", "en")
        val ways = answers.associate { it.kind to it.copies.map { copy -> copy.way to copy.text } }
        assertEquals(listOf(Way.Formatted to "in 7 days"), ways.getValue(ShownAnswer.Kind.FromNow))
        assertEquals(1, ways.getValue(ShownAnswer.Kind.Unix).size)
        val day = answers.first { it.kind == ShownAnswer.Kind.LocalTime }
        assertEquals(
            listOf(Way.Formatted to "January 5, 2027", Way.Iso to "2027-01-05"),
            day.copies.map { it.way to it.text },
        )
    }
}
