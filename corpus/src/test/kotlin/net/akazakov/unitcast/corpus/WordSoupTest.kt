package net.akazakov.unitcast.corpus

import net.akazakov.unitcast.engine.Response
import net.akazakov.unitcast.evaluator.Amount
import net.akazakov.unitcast.evaluator.Evaluation
import net.akazakov.unitcast.evaluator.PointInTime
import net.akazakov.unitcast.parser.core.ParseResult
import net.akazakov.unitcast.parser.core.tree.Node
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.util.Random

private const val QUERIES = 20_000

/** Queries that nobody would write: pieces of the corpus in a random order. The same ones in each run. */
class WordSoupTest {
    private val terms = listOf("today", "now", "Jan 31", "1 month", "0.5 month", "1/52 year", "2/7 months", "3 days") +
        listOf("1.5 years", "1 decade", "2 h", "2", "1/3", "20 eur", "5 usd/mo", "usd/year", "asin(1)") +
        listOf("(1 month + 3 days)", "(1 usd + 2 eur)/mo")
    private val signs = listOf("+", "-", "*", "/", "in", "over", "per", "for").map { " $it " }
    private val random = Random(20_261_230)
    private val rows = readCorpus().map { it.query }
    private val words = rows.flatMap { row -> Regex("""[\d.,:]+|\p{L}+|\S""").findAll(row).map { it.value } }

    @Test
    fun `random words are an error or have a printable meaning`() {
        val trees = List(QUERIES) { nextQuery() }.mapNotNull { query ->
            (RealWorld.parse(query) as? ParseResult.Success)?.let { query to it.tree }
        }
        val failures = trees.mapNotNull { (query, tree) ->
            val line = RealWorld.print(tree)
            // The app writes another name if the full one means something else there: `8 oz avdp` next to a cup.
            val isPrinted = means(line, tree) || lineInApp(query)?.let { means(it, tree) } == true
            if (isPrinted) null else "`$query` prints `$line`"
        }

        assertEquals(emptyList<String>(), failures)
        assertTrue(trees.size > QUERIES / 50) { "only ${trees.size} queries have a meaning" }
    }

    private fun means(line: String, tree: Node): Boolean =
        (RealWorld.parse(line) as? ParseResult.Success)?.let { RealWorld.areSame(it.tree, tree) } == true

    private fun lineInApp(query: String): String? = when (val response = CorpusEngine.answer(query)) {
        is Response.Answered -> response.parsed.text
        is Response.NotComputable -> response.parsed.text
        is Response.NotUnderstood -> null
    }

    /** The line states average lengths instead of months, but it has to be worth the same. */
    @Test
    fun `the line of a random formula with months, rates and dates has the same value`() {
        val answered = List(QUERIES) { nextFormula() }.mapNotNull { query ->
            (CorpusEngine.answer(query) as? Response.Answered)?.let { query to it.parsed.text }
        }
        val failures = answered.filter { (query, line) -> valueOf(query) != valueOf(line) }

        assertEquals(emptyList<Pair<String, String>>(), failures)
        assertTrue(answered.size > QUERIES / 50) { "only ${answered.size} formulas have an answer" }
    }

    private fun nextFormula(): String =
        List(2 + random.nextInt(4)) { pick(terms) + pick(signs) }.joinToString("") + pick(terms)

    /** An amount and its dimension or a moment, or `null` if the text is an error. */
    private fun valueOf(text: String): Any? {
        val tree = (RealWorld.parse(text) as? ParseResult.Success)?.tree ?: return null
        return when (val result = (RealWorld.evaluate(tree) as? Evaluation.Success)?.result) {
            is Amount -> result.value to result.dimension
            is PointInTime -> result.at
            null -> null
        }
    }

    private fun nextQuery(): String = when (random.nextInt(3)) {
        0 -> List(1 + random.nextInt(9)) { pick(words) }.joinToString(" ")
        1 -> pick(rows).split(" ").toMutableList().apply { set(random.nextInt(size), pick(words)) }.joinToString(" ")
        else -> pick(rows) + pick(listOf(" ", " + ", " in ", " * ", " per ", " / ", " of ")) + pick(rows)
    }

    private fun <T> pick(options: List<T>): T = options[random.nextInt(options.size)]
}
