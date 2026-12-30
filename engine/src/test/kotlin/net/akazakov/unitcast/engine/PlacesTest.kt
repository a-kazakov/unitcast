package net.akazakov.unitcast.engine

import net.akazakov.unitcast.parser.core.DateOrder
import net.akazakov.unitcast.parser.core.LocaleData
import net.akazakov.unitcast.parser.core.ReadingChoice
import net.akazakov.unitcast.parser.core.catalog.ZoneReading
import net.akazakov.unitcast.units.ExchangeRates
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/** Names that several places have. It is December 29, 2026, 9:36 pm in California. */
class PlacesTest {
    private val engine = Engine()

    @Test
    fun `a target has an answer for each place, the best known first`() = check(
        """
        3 pm in Portland | December 29, 2026, 3:00 pm Portland, Oregon
        | December 29, 2026, 6:00 pm Portland, Maine
        now Birmingham | December 30, 2026, 5:36 am Birmingham, United Kingdom
        | December 29, 2026, 11:36 pm Birmingham, Alabama
        now in Washington | December 30, 2026, 12:36 am Washington D.C.
        | December 29, 2026, 9:36 pm Washington State
        now in St Petersburg | December 30, 2026, 8:36 am St. Petersburg, Russia
        | December 30, 2026, 12:36 am St. Petersburg, Florida
        """,
    )

    @Test
    fun `a time at a place is converted for each place, and then shown in other forms`() = check(
        """
        3 pm Birmingham | December 30, 2026, 7:00 am Pacific (Birmingham, United Kingdom)
        | December 29, 2026, 1:00 pm Pacific (Birmingham, Alabama)
        | December 30, 2026, 3:00 pm Birmingham, United Kingdom
        | December 30, 2026, 12:00 pm UTC
        | +6.4 h
        | 1798632000
        """,
    )

    @Test
    fun `both places are named although the first one is in the zone of the user`() = check(
        """
        now in Portland | December 29, 2026, 9:36 pm Portland, Oregon
        | December 30, 2026, 12:36 am Portland, Maine
        3 pm Portland | December 29, 2026, 3:00 pm Pacific (Portland, Oregon)
        | December 30, 2026, 12:00 pm Pacific (Portland, Maine)
        | December 29, 2026, 11:00 pm UTC
        | −6.6 h
        | 1798585200
        """,
    )

    @Test
    fun `every answer says which places it is for`() = check(
        """
        3 pm Portland in Birmingham | December 29, 2026, 11:00 pm Birmingham, United Kingdom (Portland, Oregon)
        | December 30, 2026, 8:00 pm Birmingham, United Kingdom (Portland, Maine)
        | December 29, 2026, 5:00 pm Birmingham, Alabama (Portland, Oregon)
        Jan 5 at 9:00 London - Jan 5 at 9:00 Tokyo in h | 9 h (London, United Kingdom)
        | 14 h (London, Ontario)
        """,
    )

    @Test
    fun `a name with one meaning has one short answer`() = check(
        """
        now in Seattle | December 29, 2026, 9:36 pm Seattle
        now in Paris | December 30, 2026, 6:36 am Paris
        now in St Petersburg Florida | December 30, 2026, 12:36 am St. Petersburg, Florida
        3 pm in Portland ME | December 29, 2026, 6:00 pm Portland, Maine
        """,
    )

    @Test
    fun `a choice leads, and the other places stay below it`() {
        val word = answer("now in Birmingham").alternatives.single()
        val picked = answer("now in Birmingham", choices = listOf(ReadingChoice(word.span, word.options[1])))

        assertEquals(listOf("Birmingham, United Kingdom", "Birmingham, Alabama"), namesOf(word.options))
        assertEquals("December 29, 2026, 9:36 pm Pacific → Birmingham, Alabama", picked.parsed.text)
        assertEquals(
            listOf(
                "December 29, 2026, 11:36 pm Birmingham, Alabama",
                "December 30, 2026, 5:36 am Birmingham, United Kingdom",
            ),
            picked.answers.map { it.text },
        )
        assertEquals(word.options, picked.alternatives.single().options)
    }

    @Test
    fun `a picked place is a use that puts it first the next time`() {
        val word = answer("now in Portland").alternatives.single()
        val picked = answer("now in Portland", choices = listOf(ReadingChoice(word.span, word.options[1])))
        val again = answer("9 am Portland", favourites = picked.units.associateWith { 1.0 })

        assertEquals(emptyList<String>(), answer("now in Portland").units)
        assertEquals(1, picked.units.size)
        assertEquals(listOf("Portland, Maine", "Portland, Oregon"), namesOf(again.alternatives.single().options))
        assertEquals("December 30, 2026, 9:00 am Portland, Maine", again.parsed.text)
        assertEquals(emptyList<String>(), again.units)
        assertEquals(picked.units, answer("now in Portland").answers[1].units, "a copy is a use, too")
    }

    @Test
    fun `no more answers than wanted`() {
        assertEquals(3, answer("now in Springfield", count = 3).answers.size)
        assertEquals(1, answer("now in Springfield", count = 1).answers.size)
    }

    private fun namesOf(readings: List<Any>) = readings.map { (it as ZoneReading).name }

    /** Lines with a query and its answers; a line without a query continues with the answers of the one before. */
    private fun check(table: String) {
        val lines = table.trimIndent().trim()
        val queries = lines.lines().map { it.substringBefore('|').trim() }.filter { it.isNotEmpty() }
        val actual = queries.joinToString("\n") { query ->
            query + answer(query).answers.joinToString("\n") { " | ${it.text}" }.replace("\n |", "\n|")
        }
        assertEquals(lines, actual)
    }

    private fun answer(
        text: String,
        count: Int = 24,
        choices: List<ReadingChoice> = emptyList(),
        favourites: Map<String, Double> = emptyMap(),
    ): Response.Answered {
        val locale = LocaleData("US", '.', ',', DateOrder.MonthFirst)
        val rates = ExchangeRates(LocalDate.of(2026, 12, 29), emptyMap())
        val options = Options(count, choices, favourites)
        val now = Instant.parse("2026-12-30T05:36:00Z")
        val request = Request(text, locale, now, ZoneId.of("America/Los_Angeles"), rates, options)
        return engine.answer(request) as Response.Answered
    }
}
