package net.akazakov.unitcast.corpus

import net.akazakov.unitcast.converter.Answer
import net.akazakov.unitcast.converter.AnswerRequest
import net.akazakov.unitcast.converter.Converter
import net.akazakov.unitcast.engine.Engine
import net.akazakov.unitcast.engine.Options
import net.akazakov.unitcast.engine.Request
import net.akazakov.unitcast.engine.Response
import net.akazakov.unitcast.engine.ShownAnswer
import net.akazakov.unitcast.evaluator.Amount
import net.akazakov.unitcast.evaluator.Evaluation
import net.akazakov.unitcast.evaluator.realOrNull
import net.akazakov.unitcast.parser.core.Fraction
import net.akazakov.unitcast.parser.core.ParseResult
import net.akazakov.unitcast.parser.core.tree.Target
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.math.BigDecimal

/** The engine as the app uses it, with the moment, place and rates of the corpus. */
internal object CorpusEngine {
    private val engine = Engine()

    fun answer(text: String, count: Int = 5): Response =
        engine.answer(Request(text, enUs, corpusNow, corpusZone, corpusRates, Options(count)))
}

/** Each of them has a zero of its own. */
private val temperatures = setOf("°C", "°F", "K")

/** Checks what the user sees for every query of the corpus. */
class AnswersTest {
    private val rows = readCorpus().filter { it.id !in disputedRows }

    @Test
    fun `every row with a value has readable answers, and every other row an error`() {
        val problems = rows.mapNotNull { row ->
            val problem = when (val response = CorpusEngine.answer(row.query)) {
                is Response.Answered -> if (row.error == null) problemWith(response.answers) else "has an answer"
                is Response.NotUnderstood, is Response.NotComputable -> if (row.error == null) "is an error" else null
            }
            problem?.let { "${row.id} `${row.query}` $it" }
        }

        assertEquals(emptyList<String>(), problems)
    }

    @Test
    fun `a row that states its answer has only this one, unless its target means several, and it can be typed again`() {
        val stated = rows.filter { it.answer != null }
        val actual = stated.map { row ->
            val answers = answersTo(row.query).orEmpty()
            val isOpen = (CorpusEngine.answer(row.query) as? Response.Answered)?.hasManyTargets == true
            "${row.query} | ${if (isOpen) answers.take(1) else answers}"
        }

        assertEquals(stated.map { "${it.query} | [${it.answer}]" }, actual)
        assertEquals(emptyList<String>(), stated.mapNotNull { it.answer }.filter { answersTo(it) == null })
        assertTrue(stated.size > 50) { "only ${stated.size} rows state their answer" }
    }

    private fun answersTo(text: String): List<String>? =
        (CorpusEngine.answer(text) as? Response.Answered)?.answers?.map { it.text }

    @Test
    fun `the unit that a query asks for is the main answer, with the value of the corpus`() {
        val converter = Converter(corpusRates)
        val request = AnswerRequest(5, emptyMap(), emptyList(), corpusNow, english.zones.nameOf(corpusZone))
        val ordinary = rows.mapNotNull { row -> amountFor(row)?.let { row to it } }
            .filter { (_, amount) -> amount.value.realOrNull() != null }
        val asked = ordinary.filter { (_, amount) -> amount.target is Target.Unit }
        val problems = asked.filterNot { (row, amount) ->
            val main = converter.answersTo(amount, request).first() as Answer.Quantity
            isClose(Fraction.of(BigDecimal(row.value)), main.amount)
        }

        assertEquals(emptyList<String>(), problems.map { (row, _) -> "${row.id} `${row.query}`" })
        assertTrue(asked.size > 1100) { "only ${asked.size} rows ask for a unit" }
    }

    private fun amountFor(row: CorpusRow): Amount? = (RealWorld.parse(row.query) as? ParseResult.Success)
        ?.let { RealWorld.evaluate(it.tree) as? Evaluation.Success }?.result as? Amount

    private fun problemWith(answers: List<ShownAnswer>): String? {
        val texts = answers.map { it.label }
        val quantities = answers.filter { it.kind == ShownAnswer.Kind.Quantity && it.unit !in temperatures }
        val zeros = quantities.count { it.number == "0" }
        return when {
            answers.isEmpty() -> "has no answer"
            texts.distinct() != texts -> "repeats an answer: $texts"
            zeros != 0 && zeros != quantities.size -> "is zero and is not: $texts"
            else -> null
        }
    }
}
