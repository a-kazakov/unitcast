package net.akazakov.unitcast.corpus

import com.sun.management.ThreadMXBean
import net.akazakov.unitcast.language.LanguageSet
import net.akazakov.unitcast.parser.core.ParseResult
import net.akazakov.unitcast.parser.core.Query
import net.akazakov.unitcast.parser.core.QueryParser
import net.akazakov.unitcast.parser.core.catalog.UnitCatalog
import net.akazakov.unitcast.parser.core.print.ParsedLinePrinter
import net.akazakov.unitcast.parser.rules.contextRules
import net.akazakov.unitcast.units.UnitData
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.lang.management.ManagementFactory
import java.util.concurrent.FutureTask

/** Four times the length needs four to five times the work. It would be 16 if it grew with the square of the length. */
private const val MOST_GROWTH = 6.5

private const val SMALL_STACK = 512L * 1024

/** The chains below need up to 320 million bytes. */
private const val MOST_WORK = 500_000_000L

/**
 * The search is fast on every input, because its work is limited and not because the input is usually short. The work
 * is the memory that it takes: unlike the time, this is the same on every machine. There are several languages,
 * because each word has to be weighed with all of them.
 */
class BoundsTest {
    private val words = LanguageSet(listOf("en", "ko", "de"), shown = "en")
    private val catalog = UnitCatalog(words.spellings, UnitData.clock, UnitData.angles)
    private val parser = QueryParser(catalog, words, contextRules)
    private val printer = ParsedLinePrinter(words)

    @Test
    fun `many ambiguous words`() {
        assertEquals("fine", outcomeOf(repeated("8 oz", 100, " + ")))
        assertEquals("fine", outcomeOf(repeated("8 oz", 100, " + ") + " in cups"))
        assertEquals("fine", outcomeOf(repeated("8 oz", 100, " * ")))
        assertEquals("fine", outcomeOf(repeated("8 oz", 100, " / ")))
        assertEquals("fine", outcomeOf("max(" + repeated("8 oz", 100, ", ") + ")"))
        assertEquals("fine", outcomeOf("max(" + repeated("8 oz", 100, ", ") + ") in cups"))
        assertEquals("fine", outcomeOf(repeated("8 oz / 3 oz * ", 40) + "2"))
    }

    @Test
    fun `the same ambiguous word many times`() {
        assertEquals("MissingOperator", outcomeOf("5" + repeated(" in", 120) + " 5"))
        assertEquals("fine", outcomeOf(repeated("in", 120, " ")))
        assertEquals("TooComplex", outcomeOf("5 " + repeated("oz", 120, "/")))
        assertEquals("fine", outcomeOf("5 " + repeated("oz", 15, "/")))
    }

    @Test
    fun `deep nesting`() {
        assertEquals("fine", outcomeOf(repeated("(", 30) + "8 oz" + repeated(")", 30)))
        assertEquals("TooComplex", outcomeOf(repeated("(", 400)))
        assertEquals("TooComplex", outcomeOf(repeated("(", 40) + "5" + repeated(")", 40)))
        assertEquals("TooComplex", outcomeOf("5 km/" + repeated("(", 400)))
        assertEquals("TooComplex", outcomeOf(repeated("- ", 400) + "5"))
        assertEquals("TooComplex", outcomeOf(repeated("2^", 400) + "5"))
        assertEquals("TooComplex", outcomeOf(repeated("2^-", 300) + "5"))
        assertEquals("TooComplex", outcomeOf(repeated("abs(", 200) + "5"))
        assertEquals("TooComplex", outcomeOf(repeated("between ", 400) + "5"))
        assertEquals("TooComplex", outcomeOf(repeated("10% of ", 200) + "5"))
        assertEquals("fine", outcomeOf(repeated("10% of ", 30) + "5"))
    }

    @Test
    fun `chains of percent changes double the tree`() {
        assertEquals("fine", outcomeOf("80" + repeated(" - 10%", 8)))
        assertEquals("TooComplex", outcomeOf("80" + repeated(" - 10%", 40)))
        assertEquals("fine", outcomeOf(repeated("10% off ", 8) + "80"))
        assertEquals("TooComplex", outcomeOf(repeated("10% off ", 50) + "80"))
    }

    @Test
    fun `long chains`() {
        assertEquals("fine", outcomeOf(repeated("1", 500, "+")))
        assertEquals("TooComplex", outcomeOf(repeated("1", 501, "+")))
        assertEquals("fine", outcomeOf("9:00" + repeated(" + 1 min", 300)))
        assertEquals("fine", outcomeOf(repeated("7", 100, " x ") + " km"))
        assertEquals("fine", outcomeOf("1" + repeated("!", 500)))
        assertEquals("TooComplex", outcomeOf("1" + repeated("!²", 260)))
        assertEquals("TooComplex", outcomeOf(repeated("(", 15) + "1" + repeated(repeated("!²", 25) + ")", 15)))
        assertEquals("TooComplex", outcomeOf(repeated("a", 20_001)))
        assertEquals("UnknownWord", outcomeOf(repeated("q", 20_000)))
    }

    @Test
    fun `huge numbers`() {
        assertEquals("fine", outcomeOf(repeated("9", 19_000)))
        assertEquals("fine", outcomeOf("5 km * 1e99999"))
        assertEquals("fine", outcomeOf(repeated("1e99999", 300, " * ") + " km"))
        assertEquals("InvalidNumber", outcomeOf("1e100001"))
        assertEquals("InvalidNumber", outcomeOf("1e99999999999"))
        assertEquals("InvalidNumber", outcomeOf("5 km^99999999999"))
        assertEquals("IncompatibleUnits", outcomeOf("(5 km)^(" + repeated("1e99999", 300, " * ") + ")"))
    }

    @Test
    fun `the work grows in step with the length`() {
        val chains = mapOf<String, (Int) -> String>(
            "numbers" to { repeated("1", 4 * it, "+") },
            "units" to { "9:00" + repeated(" + 1 min", 3 * it) },
            "ambiguous words" to { repeated("8 oz", it, " + ") },
            "dimensions" to { repeated("7", it, " x ") + " km" },
            "signs" to { "1" + repeated("!", 4 * it) },
            "one word" to { repeated("in", it, " ") },
        )
        chains.forEach { (name, chain) ->
            // The first run also loads what every query needs.
            val (_, long, short) = listOf(100, 100, 25).map { read(chain(it)).second }
            val growth = long.toDouble() / short
            assertTrue(growth < MOST_GROWTH) { "$name: $growth times the work" }
        }
    }

    private fun repeated(text: String, count: Int, separator: String = ""): String =
        List(count) { text }.joinToString(separator)

    private fun outcomeOf(text: String): String {
        val (outcome, work) = read(text)
        assertTrue(work < MOST_WORK) { "${text.take(20)}…: $work bytes" }
        return outcome
    }

    /** Parses and prints on a small stack, as on a background thread of a phone. The outcome and the bytes it took. */
    private fun read(text: String): Pair<String, Long> {
        val task = FutureTask {
            val threads = ManagementFactory.getThreadMXBean() as ThreadMXBean
            val before = threads.currentThreadAllocatedBytes
            readOutcome(text) to threads.currentThreadAllocatedBytes - before
        }
        Thread(null, task, "small stack", SMALL_STACK).start()
        return task.get()
    }

    private fun readOutcome(text: String): String =
        when (val result = parser.parse(Query(text, enUs, corpusNow, corpusZone))) {
            is ParseResult.Success -> printer.print(result.tree, enUs).let { "fine" }
            is ParseResult.Failure -> result.error.reason.toString()
        }
}
