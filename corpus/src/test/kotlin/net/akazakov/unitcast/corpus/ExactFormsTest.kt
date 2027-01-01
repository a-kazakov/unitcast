package net.akazakov.unitcast.corpus

import net.akazakov.unitcast.engine.Engine
import net.akazakov.unitcast.engine.Options
import net.akazakov.unitcast.engine.Request
import net.akazakov.unitcast.engine.Response
import net.akazakov.unitcast.engine.ShownAnswer
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** An exact form is another calculation than that of the digits, so both must come to the same number. */
class ExactFormsTest {
    private val engine = Engine(listOf("en"))

    private fun answerTo(query: String): ShownAnswer? {
        val request = Request(query, enUs, corpusNow, corpusZone, corpusRates, Options(1))
        return (engine.answer(request) as? Response.Answered)?.answers?.first()
    }

    /** As many digits as there are, from the calculation with the most of them. */
    private fun digitsOf(answer: ShownAnswer?): String? =
        answer?.let { (it.preciseCopies().lastOrNull() ?: it.copies.first()).text }

    @Test
    fun `every form of the corpus has the digits of its answer if somebody types it again`() {
        val answers = readCorpus().map { it.query }.distinct().mapNotNull { query ->
            answerTo(query)?.takeIf { it.exact != null }?.let { query to it }
        }
        val problems = answers.mapNotNull { (query, answer) ->
            val (form, unit) = checkNotNull(answer.exact).let { it.number to it.unit }
            val isSame = digitsOf(answer) == digitsOf(answerTo(form)) && unit == answer.unit
            "$query: $answer is not $form".takeIf { !isSame }
        }
        assertEquals("", problems.joinToString("\n"))
        assertTrue(answers.size > 50, "${answers.size}")
    }
}
