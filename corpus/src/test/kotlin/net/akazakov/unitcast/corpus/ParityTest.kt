package net.akazakov.unitcast.corpus

import net.akazakov.unitcast.engine.Response
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** Goes through `parity.txt`: what people are used to ask a search engine. */
class ParityTest {
    private val rows = readResource("parity.txt").lines()
        .filter { it.isNotBlank() && !it.startsWith("#") }
        .map { it.split(" | ") }

    @Test
    fun `every query of the list has the expected line and answer`() {
        val actual = rows.map { (group, query) -> listOf(group, query) + answerTo(query) }

        assertEquals(rows.joinToString("\n", transform = ::lineOf), actual.joinToString("\n", transform = ::lineOf))
    }

    @Test
    fun `at least nine of ten queries of the list have an answer`() {
        val answered = rows.count { it.size > 2 }

        assertEquals(45, rows.size)
        assertTrue(answered * 10 >= rows.size * 9) { "only $answered of ${rows.size}" }
    }

    /** The parsed line and the first answer, or nothing. */
    private fun answerTo(query: String): List<String> = (CorpusEngine.answer(query) as? Response.Answered)
        ?.let { listOf(it.parsed.text, it.answers.first().text) }.orEmpty()

    private fun lineOf(row: List<String>): String = row.joinToString(" | ")
}
