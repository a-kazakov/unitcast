package net.akazakov.unitcast.corpus

import net.akazakov.unitcast.engine.Engine
import net.akazakov.unitcast.engine.Options
import net.akazakov.unitcast.engine.Request
import net.akazakov.unitcast.engine.Response
import net.akazakov.unitcast.parser.core.ParseResult
import net.akazakov.unitcast.parser.core.ReadingChoice
import net.akazakov.unitcast.parser.core.catalog.Reading
import net.akazakov.unitcast.parser.core.catalog.UnitReading
import net.akazakov.unitcast.parser.core.catalog.UnitSpelling
import net.akazakov.unitcast.parser.core.tree.Quantity
import net.akazakov.unitcast.units.UnitData
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.math.BigDecimal
import java.math.RoundingMode
import java.text.Normalizer
import kotlin.math.abs

/** More than any reading of the data needs. */
private const val ENOUGH = 100.0

/**
 * The same places and hints need the same number of uses to come first, whether they belong to units, money, places,
 * angles or words, and in whatever language.
 */
class OneScoreTest {
    /** One rule for all: `(3 / (1 + place) + uses) × hints`. */
    @Test
    fun `the second meaning needs as many uses whatever it is`() {
        val second = listOf(
            "20 nm" to listOf("en"),
            "$100" to listOf("en"),
            "9 am Portland" to listOf("en"),
            "sin 30" to listOf("en"),
        )
        assertEquals(
            second.map { (query) -> query to 1.5 },
            second.map { (query, codes) -> query to usesOfSecond(query, codes) },
        )
        // The same place in the second language: half of 3 + 3 uses.
        assertEquals(3.0, usesOfSecond("5 ct", listOf("es", "de"), name = "euro cents"))
        assertEquals(3.0, usesOfSecond("5 mil USD", listOf("en", "es")))
        // Each length of a year is a meaning like all others.
        assertEquals(1.5, usesOfSecond("5 years", listOf("en")))
    }

    /** Every spelling with several units, in the letter case of the data. */
    @Test
    fun `enough uses bring every unit of every word to the first place, and no word is an exception`() {
        val ambiguous = english.spellings.map { it.text }.distinct().mapNotNull { text ->
            val words = (RealWorld.parse("5 $text") as? ParseResult.Success)?.ambiguousWords.orEmpty()
            words.singleOrNull()?.takeIf { it.span.start == 2 && it.span.end == 2 + text.length }?.let { text to it }
        }
        val wrong = ambiguous.flatMap { (text, word) ->
            val scores = scoresOf(text)
            word.options.mapNotNull { reading ->
                val (start, hints) = scores[reading] ?: return@mapNotNull "$text: $reading"
                val best = word.options.mapNotNull(scores::get).maxOf { (first, hint) -> first * hint }
                val expected = maxOf(0.0, best / hints - start)
                val actual = usesToWin { uses ->
                    val result = RealWorld.parse("5 $text", preferred = listOf(reading), times = uses)
                    (result as ParseResult.Success).ambiguousWords.single().selected == reading
                }
                "$text: $reading after $actual uses, not $expected".takeUnless { abs(actual - expected) < 0.001 }
            }
        }
        assertEquals("", wrong.joinToString("\n"))
        assertTrue(ambiguous.size > 100) { "${ambiguous.size}" }
    }

    /** Of two meanings of a word, the one whose result needs fewer units counts more, but it does not decide alone. */
    @Test
    fun `a simple result is a hint`() {
        val expected = mapOf(
            "8 oz / 2 cups" to "8 US fluid ounces ÷ 2 US cups",
            "1 cup / 8 oz" to "1 US cup ÷ 8 US fluid ounces",
            "10 lb / 8 oz" to "10 pounds ÷ 8 ounces",
            "6 m / 2 s" to "6 meters ÷ 2 seconds",
            "60 miles / 30 m" to "60 miles ÷ 30 meters",
            "100 km / 50 m" to "100 kilometers ÷ 50 meters",
            "10 m * 5 ft" to "10 meters × 5 feet",
            "$100 / 5 pounds" to "100 USD ÷ 5 pounds",
            "5 pounds / 2 usd" to "5 pounds ÷ 2 USD",
        )
        assertEquals(expected, expected.mapValues { (query) -> lineOf(query) })
    }

    /** No spelling needs a mark for its country. */
    @Test
    fun `where a currency is the usual one, it is what its signs and names mean`() {
        val money = english.spellings.filter { it.reading.isMoney && !it.isUnlikely }
        val wrong = money.mapNotNull { spelling ->
            val query = if (spelling.writtenAfter) "5 ${spelling.text}" else "${spelling.text} 5"
            val usual = readingOf(query)
            val here = readingOf(query, local = setOf(spelling.reading))
            // Another kind of unit keeps its place, as in "5 pounds".
            "$query is $here, not ${spelling.reading}"
                .takeIf { usual is UnitReading && usual.isMoney && here != spelling.reading }
        }
        assertEquals("", wrong.joinToString("\n"))
        assertTrue(money.size > 300) { "${money.size}" }
    }

    @Test
    fun `a local currency does not come before a unit of another kind`() {
        val expected = mapOf("5 pounds" to "GBP", "10 L" to "HNL", "5 cup" to "CUP", "3 ps" to "GBP")
        assertEquals(
            expected.keys.associateWith { lineOf(it) },
            expected.mapValues { (query, code) -> lineOf(query, local = setOf(currency(code))) },
        )
    }

    private val UnitReading.isMoney: Boolean
        get() = count == BigDecimal.ONE &&
            factors.singleOrNull()?.let { UnitData.definitionOf(it.unit).scale.currency } != null

    private fun currency(code: String): Reading = UnitReading(UnitData.unit(code))

    /** What the only unit of the [query] means. */
    private fun readingOf(query: String, local: Set<Reading> = emptySet()): Reading? {
        val result = RealWorld.parse(query, local = local) as? ParseResult.Success
        val unit = (result?.tree as? Quantity)?.unit?.factors?.singleOrNull()?.unit
        return result?.ambiguousWords?.singleOrNull()?.selected ?: unit?.let(::UnitReading)
    }

    private fun lineOf(query: String, local: Set<Reading> = emptySet()) =
        RealWorld.print((RealWorld.parse(query, local = local) as ParseResult.Success).tree)

    /** The start and the hints of each unit called [text], from nothing but the order and the marks of the data. */
    private fun scoresOf(text: String): Map<Reading, Pair<Double, Double>> {
        val known = english.spellings.filter { plain(it.text) == plain(text) && it.canBe(text) }
            .sortedWith(compareBy({ it.text != text }, { it.isUnlikely }))
        return known.distinctBy { it.reading }.withIndex().associate { (place, spelling) ->
            val hints = (if (spelling.text == text) 1.0 else 0.5) * (if (spelling.isUnlikely) 0.25 else 1.0)
            spelling.reading to (3.0 / (1 + place) to hints)
        }
    }

    private fun plain(text: String) =
        Normalizer.normalize(text, Normalizer.Form.NFD).replace(Regex("\\p{M}"), "").lowercase()

    private fun UnitSpelling.canBe(written: String): Boolean =
        text == written || !caseSensitive || text.length == 1 || (' ' !in text && text.count(Char::isLetter) > 1)

    /** After how many uses the second meaning of the only ambiguous word comes first, or the one with this [name]. */
    private fun usesOfSecond(query: String, languages: List<String>, name: String? = null): Double {
        val engine = Engine(languages, shown = "en")
        fun answer(favourites: Map<String, Double> = emptyMap(), choices: List<ReadingChoice> = emptyList()) =
            engine.answer(
                Request(query, enUs, corpusNow, corpusZone, corpusRates, Options(1, choices, favourites)),
            ) as Response.Answered

        val word = answer().alternatives.single()
        val second = word.options.first { it.reading != word.selected && name in setOf(null, it.name) }.reading
        val picked = answer(choices = listOf(ReadingChoice(word.span, second)))
        val key = picked.units.single { it !in answer().units }
        val uses = usesToWin { answer(mapOf(key to it)).parsed.text == picked.parsed.text }
        return BigDecimal(uses).setScale(2, RoundingMode.HALF_UP).toDouble()
    }

    /** The smallest number of uses for which [isFirst], which is [ENOUGH] if there is none. */
    private fun usesToWin(isFirst: (Double) -> Boolean): Double {
        if (isFirst(0.0)) return 0.0
        var (low, high) = 0.0 to ENOUGH
        while (high - low > 0.0001) {
            val middle = (low + high) / 2
            if (isFirst(middle)) high = middle else low = middle
        }
        return high
    }
}
