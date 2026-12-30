package net.akazakov.unitcast.corpus

import net.akazakov.unitcast.language.english.EnglishLanguage
import net.akazakov.unitcast.language.english.enUs
import net.akazakov.unitcast.parser.core.ParseResult
import net.akazakov.unitcast.parser.core.Query
import net.akazakov.unitcast.parser.core.QueryParser
import net.akazakov.unitcast.parser.core.Reason
import net.akazakov.unitcast.parser.core.print.ParsedLinePrinter
import net.akazakov.unitcast.parser.core.tree.Node
import net.akazakov.unitcast.parser.core.tree.hasSameMeaningAs
import net.akazakov.unitcast.parser.rules.contextRules
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Test
import java.time.Instant
import java.time.ZoneId

/** Rows that contradict other rows or a decision. */
private val disputedRows = setOf("82-25")

/** Errors that nobody can see before the values are calculated. The query itself is well formed. */
private val errorsOfTheEvaluator = setOf("division_by_zero", "out_of_domain")

private val expectedReasons =
    mapOf(
        "unknown_word" to Reason.UnknownWord,
        "invalid_number" to Reason.InvalidNumber,
        "missing_operator" to Reason.MissingOperator,
        "incomplete" to Reason.Incomplete,
        "syntax" to Reason.Syntax,
        "incompatible_units" to Reason.IncompatibleUnits,
        "ambiguous_rate" to Reason.AmbiguousRate,
    )

/** Checks the meaning of real queries. The values follow when there is an evaluator. */
class CorpusTest {
    private val rows = readCorpus()

    @Test
    fun `every row has the expected meaning or error`() {
        val (deferred, checked) = rows.filter { it.id !in disputedRows }.partition { it.error in errorsOfTheEvaluator }
        val failures = (checked + deferred).mapNotNull(::problemWith)
        println(
            "corpus: ${rows.size} rows, ${checked.size} checked, ${deferred.size} left to the evaluator, " +
                "${disputedRows.size} disputed, ${failures.size} failed",
        )

        assertEquals(emptyList<String>(), failures)
        assertEquals(listOf(2671, 2584, 86), listOf(rows.size, checked.size, deferred.size))
    }

    @Test
    fun `every parsed line has the meaning of its query`() {
        val trees = rows.mapNotNull { row -> treeOf(row.query)?.let { row to it } }
        val failures = trees.mapNotNull { (row, tree) ->
            val line = RealWorld.print(tree)
            val again = treeOf(line)
            val isSame = again != null && again.hasSameMeaningAs(tree) && RealWorld.print(again) == line
            if (isSame) null else "${row.id} `${row.query}` prints `$line`, which means ${describe(line)}"
        }

        assertEquals(emptyList<String>(), failures)
        assertEquals(2011, trees.size)
    }

    @Test
    fun `every disputed row still disagrees`() {
        val disputed = rows.filter { it.id in disputedRows }

        assertEquals(disputedRows, disputed.map { it.id }.toSet())
        disputed.forEach { assertNotNull(problemWith(it), "${it.id} is not disputed any more") }
    }

    /** What is wrong with the answer to a query, or `null`. */
    private fun problemWith(row: CorpusRow): String? {
        val tree = treeOf(row.query)
        val isExpected = when {
            row.parsed != null -> tree != null && treeOf(row.parsed)?.hasSameMeaningAs(tree) == true
            row.error in errorsOfTheEvaluator -> tree != null
            else -> reasonOf(row.query) == expectedReasons.getValue(checkNotNull(row.error))
        }
        val expected = row.parsed ?: row.error
        return if (isExpected) null else "${row.id} `${row.query}` expects `$expected`, but is ${describe(row.query)}"
    }

    private fun treeOf(text: String): Node? = (RealWorld.parse(text) as? ParseResult.Success)?.tree

    private fun reasonOf(text: String): Reason? = (RealWorld.parse(text) as? ParseResult.Failure)?.error?.reason

    private fun describe(text: String): String = when (val result = RealWorld.parse(text)) {
        is ParseResult.Success -> "`${RealWorld.print(result.tree)}`"
        is ParseResult.Failure -> result.error.toString()
    }
}
