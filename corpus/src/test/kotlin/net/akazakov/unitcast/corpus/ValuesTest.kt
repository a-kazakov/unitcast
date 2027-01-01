package net.akazakov.unitcast.corpus

import net.akazakov.unitcast.evaluator.Amount
import net.akazakov.unitcast.evaluator.Evaluation
import net.akazakov.unitcast.evaluator.EvaluationError
import net.akazakov.unitcast.evaluator.PointInTime
import net.akazakov.unitcast.evaluator.Result
import net.akazakov.unitcast.evaluator.Scalar
import net.akazakov.unitcast.evaluator.polarForm
import net.akazakov.unitcast.parser.core.Fraction
import net.akazakov.unitcast.parser.core.ParseResult
import net.akazakov.unitcast.units.absolute
import net.akazakov.unitcast.units.compareTo
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import java.math.BigDecimal
import java.time.Instant
import java.time.OffsetDateTime

/** Forms of a number, which are not units. */
private val numberForms = setOf("", "decimal", "hexadecimal", "binary", "octal", "base 7")

/** Names of units in the corpus that nobody types in this way. */
private val typedNames =
    mapOf(
        "kt TNT" to "kilotons of TNT",
        "Kibps" to "kibibits/second",
        "C" to "coulombs",
        "C/kg" to "coulombs/kilogram",
        "rd" to "rads",
        "nt" to "nits",
        "dpt" to "diopters",
    )

private val errorsOfTheEvaluator =
    mapOf(
        "undefined" to EvaluationError.Reason.Undefined,
        "out_of_domain" to EvaluationError.Reason.OutOfDomain,
    )

private val tolerance = Fraction.of(BigDecimal("1e-9"))

internal fun isClose(expected: Fraction, actual: Fraction): Boolean =
    (expected - actual).absolute() <= expected.absolute() * tolerance

/** Both parts have to be right in relation to the size of the number. */
internal fun isClose(expected: Scalar, actual: Scalar): Boolean =
    if (expected is Scalar.Finite && actual is Scalar.Finite) {
        val limit = expected.polarForm().size * tolerance
        (expected.real - actual.real).absolute() <= limit && (expected.imaginary - actual.imaginary).absolute() <= limit
    } else {
        expected == actual
    }

/** Checks what every query of the corpus is worth: its value and dimension, its moment, or its error. */
class ValuesTest {
    private val rows = readCorpus()

    @Test
    fun `every row has the expected value or error`() {
        val problems = rows.filter { it.id !in disputedRows }.mapNotNull { row ->
            problemWith(row)?.let { "${row.id} `${row.query}` $it" }
        }
        println(
            "corpus values: ${rows.size} rows, ${rows.size - disputedRows.size - problems.size} as expected, " +
                "${disputedRows.size} disputed, ${problems.size} failed",
        )

        assertEquals(emptyList<String>(), problems)
        assertEquals(3879, rows.size)
    }

    @Test
    fun `the parsed line of every row is worth the same`() {
        val problems = rows.mapNotNull { row ->
            val tree = (RealWorld.parse(row.query) as? ParseResult.Success)?.tree
            val line = tree?.let(RealWorld::print)
            if (line == null || describe(evaluate(line)) == describe(evaluate(row.query))) null else "${row.id} `$line`"
        }

        assertEquals(emptyList<String>(), problems)
    }

    private fun problemWith(row: CorpusRow): String? {
        val evaluation = evaluate(row.query)
        val isExpected = when (val error = row.error) {
            null -> evaluation is Evaluation.Success && isExpected(row, evaluation.result)
            in errorsOfTheEvaluator -> (evaluation as? Evaluation.Failure)?.error?.reason == errorsOfTheEvaluator[error]
            else -> evaluation == null
        }
        val expected = row.error ?: "${row.value} ${row.unit}"
        return if (isExpected) null else "expects $expected, but is ${describe(evaluation)}"
    }

    private fun isExpected(row: CorpusRow, result: Result): Boolean = when (result) {
        is PointInTime -> isExpected(row, result)

        is Amount if row.unit in numberForms ->
            result.dimension.isNone && isClose(numberOf(row.value), result.value)

        is Amount -> {
            val unit = typedNames[row.unit] ?: row.unit
            val expected = (evaluate("${row.value} $unit") as Evaluation.Success).result as Amount
            expected.dimension == result.dimension && isClose(expected.value, result.value)
        }
    }

    /** The number of a row, which is a formula such as `3 + 4i` if it is not an ordinary one. */
    private fun numberOf(value: String): Scalar = value.toBigDecimalOrNull()?.let { Scalar.Finite(Fraction.of(it)) }
        ?: ((evaluate(value) as Evaluation.Success).result as Amount).value

    private fun isExpected(row: CorpusRow, point: PointInTime): Boolean = if (row.unit == "unix") {
        point.at.toInstant() == Instant.ofEpochSecond(row.value.toLong())
    } else {
        point.at.toOffsetDateTime() == OffsetDateTime.parse(row.value)
    }

    /** `null` if the text has no meaning. */
    private fun evaluate(text: String): Evaluation? =
        (RealWorld.parse(text) as? ParseResult.Success)?.let { RealWorld.evaluate(it.tree) }

    private fun describe(evaluation: Evaluation?): String = when (evaluation) {
        null -> "not understood"
        is Evaluation.Failure -> evaluation.error.reason.toString()
        is Evaluation.Success -> describe(evaluation.result)
    }

    private fun describe(result: Result): String = when (result) {
        is Amount -> "${result.value} ${result.dimension}"
        is PointInTime -> "${result.at.toOffsetDateTime()}"
    }
}
