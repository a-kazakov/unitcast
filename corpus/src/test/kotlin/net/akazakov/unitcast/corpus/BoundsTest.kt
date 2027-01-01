package net.akazakov.unitcast.corpus

import com.sun.management.ThreadMXBean
import net.akazakov.unitcast.language.LanguageSet
import net.akazakov.unitcast.language.languageCodes
import net.akazakov.unitcast.parser.core.ParseResult
import net.akazakov.unitcast.parser.core.Query
import net.akazakov.unitcast.parser.core.QueryParser
import net.akazakov.unitcast.parser.core.catalog.UnitCatalog
import net.akazakov.unitcast.parser.core.language.UnitPlace
import net.akazakov.unitcast.parser.core.print.ParsedLinePrinter
import net.akazakov.unitcast.parser.rules.contextRules
import net.akazakov.unitcast.units.UnitData
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.MethodSource
import java.lang.management.ManagementFactory
import java.math.BigDecimal
import java.util.concurrent.FutureTask

/** Four times the length needs four to five times the work. It would be 16 if it grew with the square of the length. */
private const val MOST_GROWTH = 6.5

private const val SMALL_STACK = 512L * 1024

/** The chains below need up to 450 million bytes, which is for 100 rates with all languages together. */
private const val MOST_WORK = 500_000_000L

/** The number of terms of the longer chains of each language. */
private const val LONG = 100

/**
 * The bytes for one term of another calculation. If an ambiguous word makes another valid calculation, then all that
 * follows the word has other results in it, so this much is needed for each of these words and each of the terms.
 */
private const val MOST_FOR_ONE_TERM = 4_000L

/**
 * The search is fast on every input, because its work is limited and not because the input is usually short. The work
 * is the memory that it takes: unlike the time, this is the same on every machine. There are several languages,
 * because each word has to be weighed with all of them.
 */
class BoundsTest {
    private val reader = Reader(listOf("en", "ko", "de"))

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
            "rates" to { repeated("5 m per min", it, " + ") },
            "dimensions" to { repeated("7", it, " x ") + " km" },
            "signs" to { "1" + repeated("!", 4 * it) },
            "one word" to { repeated("in", it, " ") },
            "lists" to { "average of " + repeated("8 oz", it, ", ") },
            "sums of lists" to { repeated("max 1,2", it, " + ") },
            "parts" to { repeated("1 of 2", it, " + ") + " in %" },
            "calculated parts" to { repeated("(1 + 2) of 3", it, " + ") + " in %" },
            "parts of parts" to { repeated("1", it, " of ") + " in %" },
            "a long part" to { "(" + repeated("1", it, " + ") + ") of 2 in %" },
            "days in places" to { repeated("today in Tokyo", it, " ") },
            "amounts for each" to { repeated("${'$'}3 each for 8 oz", it, " + ") },
            "rates for each" to { "8 hours each at ${'$'}3/h" + repeated(" for 2 kg", it, "") },
            "units without numbers" to { "5 * " + repeated("ft", it, " * ") },
        )
        chains.forEach { (name, chain) -> reader.assertGrowsInStep(name, longest = 100, chain = chain) }
    }

    /**
     * In each language other words have two meanings, and then the parser has to find out for each of them what the
     * query would be with the other one.
     */
    @ParameterizedTest
    @MethodSource("sets")
    fun `the work grows in step with the length in every language`(codes: List<String>) {
        val reader = Reader(codes)
        val own = UnitPlace.After(BigDecimal.ONE).let { reader.words.units.nameOf(UnitData.unit("minute"), it) }
        fun check(term: String, separator: String) {
            val chain = { count: Int -> repeated(term, count, separator) }
            val terms = reader.ambiguousWordsOf(chain(LONG)).toLong() * LONG
            reader.assertGrowsInStep("$term$separator in $codes", LONG, terms * MOST_FOR_ONE_TERM, chain)
        }
        listOf("1 min", "1 $own", "8 oz").distinct().forEach { check(it, " + ") }
        check("1 min", " - ")
    }

    /**
     * If the unit is a minus sign too, each beginning of the chain can go with each end of it. The limit for the steps
     * of the search ends that.
     */
    @ParameterizedTest
    @MethodSource("sets")
    fun `the work for rates has a limit in every language`(codes: List<String>) {
        val reader = Reader(codes)
        listOf(LONG / 4, LONG / 2, LONG).forEach { count ->
            val (_, work) = reader.read(repeated("5 m per min", count, " + "))
            assertTrue(work < MOST_WORK) { "$count rates in $codes: $work bytes" }
        }
    }

    private fun repeated(text: String, count: Int, separator: String = ""): String =
        List(count) { text }.joinToString(separator)

    private fun outcomeOf(text: String): String {
        val (outcome, work) = reader.read(text)
        assertTrue(work < MOST_WORK) { "${text.take(20)}…: $work bytes" }
        return outcome
    }

    private companion object {
        /** Each language next to English, and all of them together. */
        @JvmStatic
        fun sets(): List<List<String>> = languageCodes.map { listOf("en", it).distinct() } + listOf(languageCodes)
    }
}

/** The parser with the languages of these [codes]. */
private class Reader(codes: List<String>) {
    val words = LanguageSet(codes, shown = codes.last())
    private val catalog = UnitCatalog(words.spellings, UnitData.clock, UnitData.angles)
    private val parser = QueryParser(catalog, words, contextRules)
    private val printer = ParsedLinePrinter(words)

    /**
     * Compares a [chain] of the [longest] length with one of a quarter of it. The longer one may take [more] bytes
     * besides.
     */
    fun assertGrowsInStep(name: String, longest: Int, more: Long = 0, chain: (Int) -> String) {
        // The first run also loads what every query needs.
        val (_, long, short) = listOf(longest, longest, longest / 4).map { read(chain(it)).second }
        val growth = (long - more).toDouble() / short
        assertTrue(growth < MOST_GROWTH && long < MOST_WORK) { "$name: $growth times the work, $long bytes" }
    }

    /** How many words of the [text] can mean something else. */
    fun ambiguousWordsOf(text: String): Int = (parse(text) as? ParseResult.Success)?.ambiguousWords.orEmpty().size

    /** Parses and prints on a small stack, as on a background thread of a phone. The outcome and the bytes it took. */
    fun read(text: String): Pair<String, Long> {
        val task = FutureTask {
            val threads = ManagementFactory.getThreadMXBean() as ThreadMXBean
            val before = threads.currentThreadAllocatedBytes
            readOutcome(text) to threads.currentThreadAllocatedBytes - before
        }
        Thread(null, task, "small stack", SMALL_STACK).start()
        return task.get()
    }

    private fun parse(text: String): ParseResult = parser.parse(Query(text, enUs, corpusNow, corpusZone))

    private fun readOutcome(text: String): String = when (val result = parse(text)) {
        is ParseResult.Success -> printer.print(result.tree, enUs).let { "fine" }
        is ParseResult.Failure -> result.error.reason.toString()
    }
}
