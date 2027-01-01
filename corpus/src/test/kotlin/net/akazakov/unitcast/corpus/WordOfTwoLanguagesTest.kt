package net.akazakov.unitcast.corpus

import net.akazakov.unitcast.engine.Engine
import net.akazakov.unitcast.engine.Options
import net.akazakov.unitcast.engine.Request
import net.akazakov.unitcast.engine.Response
import net.akazakov.unitcast.parser.core.ReadingChoice
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

/** Words with different meanings in two active languages: what decides between them, and what the menu offers. */
class WordOfTwoLanguagesTest {
    private val engines = HashMap<List<String>, Engine>()

    private fun answer(
        languages: String,
        query: String,
        units: Map<String, Double> = emptyMap(),
        written: Map<String, Double> = emptyMap(),
        choices: List<ReadingChoice> = emptyList(),
    ): Response.Answered {
        val engine = engines.getOrPut(languages.split(", ")) { Engine(languages.split(", "), shown = "en") }
        val options = Options(answers = 1, choices, units, languages = written)
        return engine.answer(Request(query, enUs, corpusNow, corpusZone, corpusRates, options)) as Response.Answered
    }

    /** The parsed line, and the readings of all ambiguous words, the current one in brackets. */
    private fun describe(response: Response.Answered): String {
        val menus = response.alternatives.map { word ->
            word.options.joinToString(" / ") { if (it.reading == word.selected) "[${it.name}]" else it.name }
        }
        return (listOf(response.parsed.text) + menus).joinToString(" | ")
    }

    private fun check(table: String, describe: (languages: String, query: String) -> String) {
        val rows = table.trimIndent().lines()
        val actual = rows.map { row ->
            val (languages, query) = row.split(" | ")
            "$languages | $query | ${describe(languages, query)}"
        }
        assertEquals(rows.joinToString("\n"), actual.joinToString("\n"))
    }

    @Test
    fun `without any other sign, the order of the languages decides`() = check(
        """
        de, es | 5 ct | 5 euro cents | [euro cents] / carats
        es, de | 5 ct | 5 carats | [carats] / euro cents
        en, es | 5 mil USD | 5,000,000 USD | [5,000,000] / 5000
        es, en | 5 mil USD | 5000 USD | [5000] / 5,000,000
        """,
    ) { languages, query -> describe(answer(languages, query)) }

    @Test
    fun `the other words of the query go before the order of the languages`() = check(
        """
        de, es | 5 ct + 30 g | 5 carats + 30 grams
        es, de | 3 EUR + 5 ct | 3 EUR + 5 euro cents
        en, es | 5 mil miles | 5,000,000 miles | [5,000,000] / 5000
        es, en | 5 mil miles | 5,000,000 miles | [5,000,000] / 5000
        """,
    ) { languages, query -> describe(answer(languages, query)) }

    @Test
    fun `w is a week in English and a preposition in Polish`() {
        check(
            """
            en, pl | 1w2d | 1 week + 2 days | [1 week + 2 days] / 1 × 2 days
            pl, en | 1w2d | 1 × 2 days | [1 × 2 days] / 1 week + 2 days
            """,
        ) { languages, query -> describe(answer(languages, query)) }
        assertEquals("1 week + 2 days", answer("pl, en", "1w2d", written = mapOf("en" to 2.0)).parsed.text)
    }

    @Test
    fun `per divides in English and multiplies in Italian`() = check(
        """
        en, it | 60 per minute | 60/minute | [60/minute] / 60 × 1 minute
        it, en | 60 per minute | 60/minute | [60/minute] / 60 × 1 minute
        en, it | 60 per minuto | 60 × 1 minute | [60 × 1 minute] / 60/minute
        it, en | 60 per minuto | 60 × 1 minute | [60 × 1 minute] / 60/minute
        """,
    ) { languages, query -> describe(answer(languages, query)) }

    @Test
    fun `години are years in Bulgarian and hours in Ukrainian, and each length of a year is a meaning`() = check(
        """
        bg, uk | 5 години | 5 × 365 days | [365 days] / 366 days / 365.25 days / 365.2425 days / hours
        uk, bg | 5 години | 5 hours | [hours] / 365 days / 366 days / 365.25 days / 365.2425 days
        bg, uk | 5 години 30 хвилин | 5 hours + 30 minutes | [hours] / 365 days / 366 days / 365.25 days / 365.2425 days
        """,
    ) { languages, query -> describe(answer(languages, query)) }

    @Test
    fun `the German, Dutch, Danish and French pound of 500 grams stands directly behind the usual one`() = check(
        """
        de, en | 5 Pfund | 5 pounds | [pounds] / 500 grams / GBP / EGP / SDG / SYP / SSP / LBP / GIP / SHP / FKP / CYP / IEP
        nl, en | 5 pond | 5 pounds | [pounds] / 500 grams / GBP / EGP / SDG / SYP / SSP / LBP / GIP / SHP / FKP / CYP / IEP
        da, en | 5 pund | 5 pounds | [pounds] / 500 grams / GBP / EGP / SDG / SYP / SSP / LBP / GIP / CYP / IEP
        fr, en | 5 livres | 5 pounds | [pounds] / 500 grams / GBP / TRY / EGP / SDG / SYP / SSP / LBP / GIP / SHP / FKP / CYP / IEP
        """,
    ) { languages, query -> describe(answer(languages, query)) }

    @Test
    fun `history changes what the order of the languages says, and not what the query says`() {
        fun linesOf(languages: String, query: String, units: Map<String, Double>, written: Map<String, Double>) =
            answer(languages, query, units, written).parsed.text
        listOf("de, es", "es, de").forEach { languages ->
            val cents = mapOf("EUR-cent" to 4.0)
            assertEquals("5 euro cents", linesOf(languages, "5 ct", cents, emptyMap()))
            assertEquals("5 carats", linesOf(languages, "5 ct", mapOf("carat" to 12.0) + cents, emptyMap()))
            assertEquals("5 euro cents", linesOf(languages, "5 ct", emptyMap(), mapOf("de" to 2.0)))
            assertEquals("5 carats", linesOf(languages, "5 ct", emptyMap(), mapOf("es" to 3.0, "de" to 1.0)))
            // The score of the unit times that of the language.
            assertEquals("5 euro cents", linesOf(languages, "5 ct", mapOf("EUR-cent" to 9.0), mapOf("es" to 1.0)))
            assertEquals("5 carats", linesOf(languages, "5 ct", cents, mapOf("es" to 9.0)))
            assertEquals("5 carats + 30 grams", linesOf(languages, "5 ct + 30 g", cents, mapOf("de" to 9.0)))
        }
        assertEquals("5000 USD", linesOf("en, es", "5 mil USD", emptyMap(), mapOf("es" to 2.0)))
    }

    @Test
    fun `equal scores change nothing`() {
        val both = mapOf("en" to 1.0, "es" to 1.0)
        assertEquals("5000 USD", answer("es, en", "5 mil USD", written = both).parsed.text)
        assertEquals("5,000,000 USD", answer("en, es", "5 mil USD", written = both).parsed.text)
        val units = mapOf("EUR-cent" to 1.0, "carat" to 1.0)
        assertEquals("5 euro cents", answer("de, es", "5 ct", units).parsed.text)
        assertEquals("5 carats", answer("es, de", "5 ct", units).parsed.text)
    }

    @Test
    fun `m is a milliard in Indonesian only before money`() {
        val word = answer("en, id", "5m IDR").alternatives.single()
        val picked = answer("en, id", "5m IDR", choices = listOf(ReadingChoice(word.span, word.options[1].reading)))
        assertEquals("5,000,000,000 IDR", picked.parsed.text)
        val history = picked.units.associateWith { 4.0 } + ("meter" to 2.0)
        assertEquals("7,000,000,000 IDR", answer("en, id", "7m IDR", history).parsed.text)
        assertEquals("7 meters", answer("en, id", "7m", history).parsed.text)
    }

    @Test
    fun `with cc, which is also a teaspoon in French, the line of the target can be typed again`() {
        listOf("1 L in cc" to "1 liter → cc", "9 g/L in g/cc" to "9 grams/liter → grams/cc").forEach { (query, line) ->
            val first = answer("en, fr", query)
            assertEquals(line, first.parsed.text)
            assertEquals(first.answers.map { it.label }, answer("en, fr", line).answers.map { it.label })
        }
    }

    @Test
    fun `a choice changes the answer, and counts for the meaning and its language`() {
        val word = answer("en, es", "5 mil USD").alternatives.single()
        val picked = answer("en, es", "5 mil USD", choices = listOf(ReadingChoice(word.span, word.options[1].reading)))
        assertEquals("5000 USD | 5,000,000 / [5000]", describe(picked))

        // Without the language, which counts half, it takes more than three: (3 + 4) / 2.
        val used = picked.units.associateWith { 4.0 }
        assertEquals("7000 EUR", answer("en, es", "7 mil EUR", used).parsed.text)
        // (3 + 1) × 2.5 / 3.
        val once = picked.units.associateWith { 1.0 }
        assertEquals(setOf("es"), picked.languages)
        assertEquals("7000 EUR", answer("en, es", "7 mil EUR", once, mapOf("es" to 1.0)).parsed.text)

        val coins = answer("es, de", "5 ct").alternatives.single()
        val cent = coins.options.single { it.name == "euro cents" }.reading
        val chosen = answer("es, de", "5 ct", choices = listOf(ReadingChoice(coins.span, cent)))
        assertEquals(listOf("EUR-cent") to setOf("de"), chosen.units to chosen.languages)
        assertEquals(emptySet<String>(), answer("es, de", "5 ct").languages)
        assertEquals(setOf("es"), answer("de, es", "5 ct + 3 gramos").languages)
    }
}
