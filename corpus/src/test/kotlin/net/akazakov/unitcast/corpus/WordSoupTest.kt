package net.akazakov.unitcast.corpus

import net.akazakov.unitcast.parser.core.ParseResult
import net.akazakov.unitcast.parser.core.tree.hasSameMeaningAs
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.util.Random

private const val QUERIES = 20_000

/** Queries that nobody would write: pieces of the corpus in a random order. The same ones in each run. */
class WordSoupTest {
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
            val again = (RealWorld.parse(line) as? ParseResult.Success)?.tree
            if (again?.hasSameMeaningAs(tree) == true) null else "`$query` prints `$line`"
        }

        assertEquals(emptyList<String>(), failures)
        assertTrue(trees.size > QUERIES / 50) { "only ${trees.size} queries have a meaning" }
    }

    private fun nextQuery(): String = when (random.nextInt(3)) {
        0 -> List(1 + random.nextInt(9)) { pick(words) }.joinToString(" ")
        1 -> pick(rows).split(" ").toMutableList().apply { set(random.nextInt(size), pick(words)) }.joinToString(" ")
        else -> pick(rows) + pick(listOf(" ", " + ", " in ", " * ", " per ", " / ", " of ")) + pick(rows)
    }

    private fun <T> pick(options: List<T>): T = options[random.nextInt(options.size)]
}
