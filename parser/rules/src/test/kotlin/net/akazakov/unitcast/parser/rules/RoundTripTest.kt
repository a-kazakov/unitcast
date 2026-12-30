package net.akazakov.unitcast.parser.rules

import net.akazakov.unitcast.parser.core.DateOrder
import net.akazakov.unitcast.parser.core.LocaleData
import net.akazakov.unitcast.parser.core.ParseResult
import net.akazakov.unitcast.parser.core.print.ParsedLinePrinter
import net.akazakov.unitcast.parser.core.tree.hasSameMeaningAs
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.util.Random

private const val SEED = 20_261_229L
private const val TREES = 2000

/** The parsed line, read as a query, has the meaning of the query that it stands for. */
class RoundTripTest {
    private val withDecimalComma = LocaleData("YY", decimalSeparator = ',', groupSeparator = '.', DateOrder.DayFirst)
    private val with24Hours = LocaleData("XX", '.', ',', DateOrder.MonthFirst, is24Hour = true)
    private val queries: List<Pair<String, ParseResult.Success>> = run {
        val random = RandomQueries(Random(SEED))
        generateSequence { random.next() }
            .map { it to InventedWorld.parse(it) }
            .take(TREES * 2)
            .mapNotNull { (text, result) -> (result as? ParseResult.Success)?.let { text to it } }
            .take(TREES)
            .toList()
    }

    @Test
    fun `most random queries have a meaning`() {
        assertEquals(TREES, queries.size)
    }

    @Test
    fun `printing and parsing keeps the meaning`() {
        for (locale in listOf(InventedWorld.locale, withDecimalComma, with24Hours)) {
            for ((text, result) in queries) {
                val line = InventedWorld.print(result.tree, locale)
                val again = InventedWorld.treeOf(line, locale)

                assertTrue(result.tree.hasSameMeaningAs(again)) { "`$text` prints `$line`" }
                assertEquals(line, InventedWorld.print(again, locale), text)
            }
        }
    }

    @Test
    fun `the line has no words but units, dates, zones and functions`() {
        val prepositions = Regex("""\b(per|at|for|in|to|into|of|off|on|by|than|after|before|from|ago|and|a|each)\b""")

        for ((text, result) in queries) {
            val line = InventedWorld.print(result.tree)

            assertEquals(null, prepositions.find(line)?.value, text)
        }
    }

    @Test
    fun `every segment of the line points into the query`() {
        for ((text, result) in queries) {
            val line = ParsedLinePrinter(InventedLanguage).print(result.tree, InventedWorld.locale)
            val ends = line.segments.map { it.printed.end }

            assertTrue(line.segments.all { it.source.end <= text.length && it.source.start < it.source.end }, text)
            assertTrue(line.segments.zip(ends.drop(1)).all { (segment, next) -> segment.printed.end <= next }, text)
            assertTrue(ends.all { it <= line.text.length }, text)
        }
    }
}
