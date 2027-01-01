package net.akazakov.unitcast.corpus

import net.akazakov.unitcast.engine.Engine
import net.akazakov.unitcast.engine.Options
import net.akazakov.unitcast.engine.Request
import net.akazakov.unitcast.engine.Response
import net.akazakov.unitcast.parser.core.ReadingChoice
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** A year and a month have several lengths, each of which is a reading of the word. */
class YearsAndMonthsTest {
    private val engine = Engine()

    @Test
    fun `the line and the first answer say which length is taken`() {
        val rows =
            """
            1 year | 365 days | 365 days
            3 months | 3 × 30 days | 90 days
            1 year in months | 365 days → months (30 days) | 12.17 mo (30 days)
            1 decade in days | 3650 days → days | 3,650 days
            60000 USD/year in USD/month | 60,000 USD/365 days → USD/30 days | 4,931.51 USD/mo (30 days)
            100 USD/month over 1 year | 100 USD/30 days × 365 days | 1,216.67 USD
            20 EUR/mo in EUR/day | 20 EUR/30 days → EUR/day | 0.67 EUR/day
            1000 days in months | 1000 days → months (30 days) | 33.33 mo (30 days)
            100 USD per 3 months | 100 USD ÷ (3 × 30 days) | 33.33 USD/mo
            100 days | 100 days | 14.29 weeks
            1 century in days | 36,500 days → days | 36,500 days
            5 per month | 5/(30 days) | 0.00000193 Hz
            1 month / 1 decade | 30 days/3650 days | 0.008219178082
            1 year / days | 365 days/day | 1 yr/day
            Jan 31 + 1 month | January 31, 2027 + 1 month | February 28, 2027
            Jan 31 + (1 year - 12 months) | January 31, 2027 + (1 year − 12 months) | January 31, 2027
            Jan 31 + (0.5 month - 15 days) | January 31, 2027 + 0 days | January 31, 2027
            Jan 31 + 10 USD / (10 USD/month) | January 31, 2027 + 10 USD ÷ 10 USD/30 days | March 2, 2027, 12:00 am Pacific
            """.trimIndent().lines()
        val actual = rows.map { row ->
            val query = row.substringBefore(" | ")
            val response = answer(query)
            "$query | ${response.parsed.text} | ${response.answers.first().label}"
        }

        assertEquals(rows.joinToString("\n"), actual.joinToString("\n"))
    }

    @Test
    fun `the menu has every length, also in a denominator, but not for the calendar or a target`() {
        val years = listOf("365 days", "366 days", "365.25 days", "365.2425 days")
        val months = listOf("30 days", "31 days", "28 days", "29 days") +
            listOf("365/12 days", "365.25/12 days", "365.2425/12 days")

        assertEquals(listOf(years), menusOf("1 year"))
        assertEquals(listOf(months), menusOf("20 EUR/mo in EUR/day"))
        assertEquals(listOf(years, months), menusOf("60000 USD/year * 1 month"))
        listOf("Jan 31 + 1 month", "today - 2 years", "1000 days in months").forEach { query ->
            assertEquals(emptyList<List<String>>(), menusOf(query), query)
        }
    }

    @Test
    fun `a choice changes the line and the answer`() {
        val picked = pick("1 year in days", 1)

        assertEquals("366 days → days", picked.parsed.text)
        assertEquals("366 days", picked.answers.first().text)
        assertEquals("20 EUR/31 days → EUR/day", pick("20 EUR/mo in EUR/day", 1).parsed.text)
        assertEquals("365/12 days → hours", pick("1 month in hours", 4).parsed.text)
    }

    @Test
    fun `the length that the user takes most often goes first, and a decade follows the year`() {
        val history = usesOf(pick("1 year in days", 3).units)

        assertEquals("365.2425 days → days", answer("1 year in days", history).parsed.text)
        assertEquals("3652.425 days → days", answer("1 decade in days", history).parsed.text)
        assertEquals("3 × 30 days", answer("3 months", history).parsed.text)
        assertEquals("365 days → days", answer("1 year in days", history + ("year" to 9.0)).parsed.text)
        assertEquals("2.74 yr (365.2425 days)", answer("1000 days in years", history).answers.first().label)
        assertEquals("1000 days → years (365.2425 days)", answer("1000 days in years", history).parsed.text)
    }

    @Test
    fun `a length in a price counts for the word everywhere`() {
        val history = usesOf(pick("310 USD/month in USD/day", 1).units)

        assertEquals("310 USD/31 days → USD/day", answer("310 USD/month in USD/day", history).parsed.text)
        assertEquals("31 days", answer("1 month", history).parsed.text)
        val yearly = usesOf(pick("366 USD/year in USD/day", 1).units)
        assertEquals("1.00 USD/day", answer("366 USD/year in USD/day", yearly).answers.first().text)
    }

    @Test
    fun `an answer to a query with several lengths takes the first one and says it`() {
        assertEquals("1.9 mo (31 days)", sumOfMonths(1, 2))
        assertEquals("2.11 mo (28 days)", sumOfMonths(2, 1))
        assertEquals("2 mo", sumOfMonths(1, 1))
    }

    /** The first answer for two months with the readings at these [indexes]. */
    private fun sumOfMonths(vararg indexes: Int): String {
        val query = "1 month + 1 month"
        val choices = answer(query).alternatives.zip(indexes.toList()) { word, index ->
            ReadingChoice(word.span, word.options[index].reading)
        }
        return answer(query, choices = choices).answers.first().label
    }

    @Test
    fun `each length of a target is an answer`() {
        assertEquals(
            listOf(
                "33.33 mo (30 days)",
                "32.26 mo (31 days)",
                "35.71 mo (28 days)",
                "34.48 mo (29 days)",
                "32.88 mo (365/12 days)",
                "32.85 mo (365.25/12 days)",
                "32.85 mo (365.2425/12 days)",
            ),
            answer("1000 days in months").answers.map { it.label },
        )
    }

    @Test
    fun `a target with a count or with two units has the lengths too`() {
        val prices = answer("20 USD/month in USD/3 months").answers.map { it.label }
        val durations = answer("400 days to years+months").answers.map { it.label }

        assertEquals(listOf("60.00 USD/3 mo (30 days)", "62.00 USD/3 mo (31 days)"), prices.take(2))
        assertEquals(listOf("1 yr 1.17 mo (365 days; 30 days)", "1 yr 1.13 mo (366 days; 30 days)"), durations.take(2))
        assertEquals(5, durations.size)
    }

    @Test
    fun `an answer that brings a month into the query says its length`() {
        val month = answer("100 days").answers.first { it.text.endsWith(" mo") }

        assertEquals("3.33 mo (30 days)", month.label)
        val prices = answer("20 USD/mo").answers.associate { it.text to it.label }
        assertEquals("243.33 USD/yr (365 days)", prices["243.33 USD/yr"])
        assertEquals("18.75 EUR/mo", prices["18.75 EUR/mo"])
    }

    private fun menusOf(query: String): List<List<String>> =
        answer(query).alternatives.map { word -> word.options.map { it.name } }

    /** The answer after the user picks the reading at this [index] for the first word with a menu. */
    private fun pick(query: String, index: Int): Response.Answered {
        val word = answer(query).alternatives.first()
        return answer(query, choices = listOf(ReadingChoice(word.span, word.options[index].reading)))
    }

    private fun answer(
        query: String,
        favourites: Map<String, Double> = emptyMap(),
        choices: List<ReadingChoice> = emptyList(),
    ): Response.Answered {
        val options = Options(5, choices, favourites)
        return engine.answer(Request(query, enUs, corpusNow, corpusZone, corpusRates, options)) as Response.Answered
    }
}
