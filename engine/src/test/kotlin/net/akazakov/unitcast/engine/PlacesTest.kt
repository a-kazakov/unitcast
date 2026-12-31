package net.akazakov.unitcast.engine

import net.akazakov.unitcast.parser.core.DateOrder
import net.akazakov.unitcast.parser.core.LocaleData
import net.akazakov.unitcast.parser.core.ReadingChoice
import net.akazakov.unitcast.units.ExchangeRates
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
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
    fun `a time at a place is for the place that the menu has chosen`() = check(
        """
        3 pm Birmingham | December 30, 2026, 7:00 am Pacific
        | in 9.4 h
        | 1798642800
        """,
    )

    @Test
    fun `both places are named although the first one is in the zone of the user`() = check(
        """
        now in Portland | December 29, 2026, 9:36 pm Portland, Oregon
        | December 30, 2026, 12:36 am Portland, Maine
        """,
    )

    @Test
    fun `places with the same time have an answer each`() {
        val answers = answer("now in Springfield").answers.map { it.text }
        assertEquals(answers.distinct(), answers)
        assertTrue(answers.any { it.endsWith("Springfield, Missouri") }) { "$answers" }
        assertTrue(answers.any { it.endsWith("Springfield, Illinois") }) { "$answers" }
    }

    @Test
    fun `only the target has an answer for each place`() = check(
        """
        3 pm Portland in Birmingham | December 29, 2026, 11:00 pm Birmingham, United Kingdom
        | December 29, 2026, 5:00 pm Birmingham, Alabama
        Jan 5 at 9:00 London - Jan 5 at 9:00 Tokyo in h | 9 h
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
    fun `the target has no menu, and its line does not say which place it is`() {
        val open = answer("3 pm Seattle in London")
        val clear = answer("3 pm Seattle in London Ontario")

        assertEquals("December 29, 2026, 3:00 pm Seattle → London", open.parsed.text)
        assertEquals(emptyList<WordChoice>(), open.alternatives)
        assertEquals(2, open.answers.size)
        assertEquals("December 29, 2026, 3:00 pm Seattle → London, Ontario", clear.parsed.text)
        assertEquals(listOf("December 29, 2026, 6:00 pm London, Ontario"), clear.answers.map { it.text })
    }

    @Test
    fun `a choice before the target changes the place, its line and the answer`() {
        val first = answer("3 pm London in Seattle")
        val word = first.alternatives.single()
        val picked = answer(
            "3 pm London in Seattle",
            choices = listOf(ReadingChoice(word.span, word.options[1].reading)),
        )

        assertEquals(listOf("London, United Kingdom", "London, Ontario"), namesOf(word.options))
        assertEquals("December 30, 2026, 3:00 pm London, United Kingdom → Seattle", first.parsed.text)
        assertEquals(listOf("December 30, 2026, 7:00 am Seattle"), first.answers.map { it.text })
        assertEquals("December 30, 2026, 3:00 pm London, Ontario → Seattle", picked.parsed.text)
        assertEquals(listOf("December 30, 2026, 12:00 pm Seattle"), picked.answers.map { it.text })
        assertEquals(word.options, picked.alternatives.single().options)
    }

    @Test
    fun `a place that the user has picked twice goes first the next time`() {
        val word = answer("9 am Portland").alternatives.single()
        val picked = answer("9 am Portland", choices = listOf(ReadingChoice(word.span, word.options[1].reading)))
        val again = answer("9 am Portland", favourites = picked.units.associateWith { 2.0 })

        assertEquals(emptyList<String>(), answer("9 am Portland").units)
        assertEquals(1, picked.units.size)
        assertEquals(listOf("Portland, Maine", "Portland, Oregon"), namesOf(again.alternatives.single().options))
        assertEquals("December 30, 2026, 9:00 am Portland, Maine", again.parsed.text)
        assertEquals(emptyList<String>(), again.units)
        assertEquals(picked.units, answer("now in Portland").answers[1].units, "a copy is a use, too")
        assertEquals(
            listOf("December 30, 2026, 12:36 am Portland, Maine", "December 29, 2026, 9:36 pm Portland, Oregon"),
            answer("now in Portland", favourites = picked.units.associateWith { 2.0 }).answers.map { it.text },
        )
    }

    @Test
    fun `each meaning of a target is an answer, also if there are more of them than wanted`() {
        assertEquals(listOf(1, 1), listOf("3 pm Portland", "now in Seattle").map { answer(it, count = 1).answers.size })
        assertEquals(2, answer("now in Portland", count = 1).answers.size)
    }

    private fun namesOf(readings: List<NamedReading>) = readings.map { it.name }

    /** Lines with a query and its answers; a line without a query goes on with the answers of the one before. */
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
