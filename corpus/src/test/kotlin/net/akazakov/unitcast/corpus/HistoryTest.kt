package net.akazakov.unitcast.corpus

import net.akazakov.unitcast.engine.Engine
import net.akazakov.unitcast.engine.Options
import net.akazakov.unitcast.engine.Request
import net.akazakov.unitcast.engine.Response
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

/** Which units lead the answers of a user who has used some units more than others. */
class HistoryTest {
    private val engine = Engine()

    @Test
    fun `the unit of a calculation is the first one of the query, unless the user uses another one much more`() {
        check(
            """
            20 EUR + 10 USD | | 29.38 EUR · 31.33 USD · 5,099.29 JPY
            20 EUR + 10 USD | USD 2, EUR 1 | 29.38 EUR · 31.33 USD · 5,099.29 JPY
            20 EUR + 10 USD | USD 5, EUR 1 | 31.33 USD · 29.38 EUR · 5,099.29 JPY
            20 EUR + 10 USD | EUR 2, USD 1 | 29.38 EUR · 31.33 USD · 5,099.29 JPY
            (20 EUR + 10 usd)/mo | | 29.38 EUR/mo · 31.33 USD/mo · 357.41 EUR/yr
            (20 EUR + 10 usd)/mo | USD 5, EUR 1 | 31.33 USD/mo · 29.38 EUR/mo · 357.41 EUR/yr
            (20 EUR + 10 usd)/mo | EUR 2, USD 1 | 29.38 EUR/mo · 31.33 USD/mo · 357.41 EUR/yr
            (20 EUR + 10 usd)/mo over 3 months | | 88.13 EUR · 93.99 USD · 15,297.87 JPY
            (20 EUR + 10 usd)/mo over 3 months | USD 5, EUR 1 | 93.99 USD · 88.13 EUR · 15,297.87 JPY
            (20 EUR + 10 usd)/mo over 3 months | EUR 2, USD 1 | 88.13 EUR · 93.99 USD · 15,297.87 JPY
            5 km + 3 mi | | 9.83 km · 6.11 mi
            5 km + 3 mi | mile 2, kilometer 1 | 9.83 km · 6.11 mi
            5 km + 3 mi | mile 9, kilometer 1 | 6.11 mi · 9.83 km
            5 km + 3 mi | kilometer 2, mile 1 | 9.83 km · 6.11 mi
            (5 km + 3 mi)/h | | 9.83 km/h · 2.73 m/s
            (5 km + 3 mi)/h | kilometer 2, mile 1 | 9.83 km/h · 2.73 m/s
            2.5 USD/h + 20 EUR/mo | EUR 1 | 2.53 USD/h · 2.37 EUR/h · 60.71 USD/day
            1 acre + 500 m^2 | meter 1 | 1.12 acres · 4,546.86 m²
            """,
        )
    }

    @Test
    fun `other units follow those of the query, the most used first`() {
        check(
            """
            100 usd + 50 usd | | 150.00 USD · 140.64 EUR
            100 usd + 50 usd | CHF 5, USD 1 | 150.00 USD · 129.90 CHF · 140.64 EUR
            20 EUR + 10 USD | CHF 5, USD 1 | 29.38 EUR · 31.33 USD · 27.13 CHF
            20 USD/mo | | 243.33 USD/yr · 18.75 EUR/mo
            20 USD/mo | CHF 5, EUR 1 | 17.32 CHF/mo · 243.33 USD/yr · 18.75 EUR/mo
            50 USD/h | day 2 | 1,200.00 USD/day · 46.88 EUR/h
            20 g/person | ounce 1 | 0.71 oz/person
            100 km/h | meter 1, second 1 | 62.14 mph · 91.13 ft/s
            """,
        )
    }

    @Test
    fun `an answer in several units has a place by the uses of its set`() {
        check(
            """
            180 cm | | 5.91 ft · 5 ft 10.87 in · 70.87 in
            180 cm | centimeter 5, foot 5, inch 5, foot+inch 5 | 5 ft 10.87 in · 5.91 ft · 70.87 in
            180 cm | centimeter 6, foot 6, inch 5, foot+inch 5 | 5 ft 10.87 in · 5.91 ft · 70.87 in
            180 cm | meter 7, foot 5, inch 5, foot+inch 5 | 5 ft 10.87 in · 5.91 ft · 70.87 in
            180 cm | foot 9, meter 8, inch 1, foot+inch 1 | 5.91 ft · 5 ft 10.87 in · 70.87 in
            1 m + 80 cm + 0 m | foot 5, inch 5, foot+inch 5 | 1.8 m · 5 ft 10.87 in · 5.91 ft
            75 kg | stone 1, pound 1, stone+pound 1 | 165.35 lb · 165 lb 5.55 oz · 11 st 11.35 lb
            75 kg | pound 4, stone 1 | 165.35 lb · 11.81 st · 165 lb 5.55 oz
            """,
        )
    }

    @Test
    fun `a use of a compound unit counts for its parts`() {
        check(
            """
            20 EUR + 10 USD | EUR 3, USD 2 | 29.38 EUR · 31.33 USD
            20 EUR + 10 USD | EUR 3, USD 2, USD/month 2 | 29.38 EUR · 31.33 USD
            20 USD/day | CHF/month 3 | 600.00 USD/mo · 17.32 CHF/day
            1 kg | EUR/100 gram 1 | 2.2 lb · 2 lb 3.27 oz
            300 km | USD/100 kilometer 1 | 186.41 mi · 328,083.99 yd
            ${'$'}30/kg | EUR/100 gram 1 | 13.61 USD/lb · 28.13 EUR/kg
            """,
        )
    }

    @Test
    fun `a unit that the query converts away, or that has an odd number, does not lead`() {
        check(
            """
            0.5 btc at 60000 usd/btc | BTC 5, USD 1 | 30,000.00 USD · 0.613026 BTC
            40 h/week at ${'$'}20/h | hour 5 | 800.00 USD/week · 4.76 USD/h
            20 USD/mo | hour 9, CHF 1 | 243.33 USD/yr · 18.75 EUR/mo
            100 km/h | minute 9 | 62.14 mph · 91.13 ft/s
            10 W * 3 h | day 9 | 30 Wh · 108 kJ
            """,
        )
    }

    @Test
    fun `the parts of a unit do not change what a word means`() {
        val pressure = uses("pound-force/inch^2 9")

        assertEquals("5 pounds", answer("5 pounds", pressure, 1).parsed.text)
    }

    @Test
    fun `the short symbols of a combined duration mean nothing else for somebody who uses its units`() {
        val uses = uses("week 9, minute 9")

        assertEquals("10 watts × 3 hours", answer("10 w * 3 h", uses, 1).parsed.text)
        assertEquals("10 watts", answer("10w", uses, 1).parsed.text)
        assertEquals("10 meters", answer("10 m", uses, 1).parsed.text)
        assertEquals("1 week + 2 days", answer("1w2d", uses, 1).parsed.text)
        assertEquals("13 minutes + 20 seconds", answer("13m20s", uses, 1).parsed.text)
    }

    /** Lines of a query, the uses of the user and the first answers. */
    private fun check(table: String) {
        val expected = table.trimIndent().trim().lines()
        val actual = expected.map { line ->
            val (query, uses, answers) = line.split("|").map { it.trim() }
            val shown = answer(query, uses(uses), answers.split(" · ").size).answers.joinToString(" · ") { it.text }
            listOf(query, uses, shown).joinToString(" | ").replace("|  |", "| |")
        }
        assertEquals(expected.joinToString("\n"), actual.joinToString("\n"))
    }

    private fun uses(text: String): Map<String, Double> = text.split(", ").filter { it.isNotEmpty() }
        .associate { it.substringBeforeLast(' ') to it.substringAfterLast(' ').toDouble() }

    private fun answer(query: String, uses: Map<String, Double>, count: Int): Response.Answered {
        val options = Options(count, favourites = uses)
        return engine.answer(Request(query, enUs, corpusNow, corpusZone, corpusRates, options)) as Response.Answered
    }
}
