package net.akazakov.unitcast.parser.rules

import net.akazakov.unitcast.parser.core.AmbiguousWord
import net.akazakov.unitcast.parser.core.DateOrder
import net.akazakov.unitcast.parser.core.LocaleData
import net.akazakov.unitcast.parser.core.ParseResult
import net.akazakov.unitcast.parser.core.ReadingChoice
import net.akazakov.unitcast.parser.core.Reason
import net.akazakov.unitcast.parser.core.Span
import net.akazakov.unitcast.parser.core.catalog.Reading
import net.akazakov.unitcast.parser.core.catalog.UnitReading
import net.akazakov.unitcast.parser.core.catalog.WordReading
import net.akazakov.unitcast.parser.core.catalog.ZoneReading
import net.akazakov.unitcast.parser.rules.InventedWorld.assertFailures
import net.akazakov.unitcast.parser.rules.InventedWorld.assertMeanings
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

/** Ambiguous words, and words that several rules want. `dax` is heavy first and wet second. */
class ReadingsTest {
    @Test
    fun `the first reading wins if nothing rules it out`() {
        assertMeanings(
            "8 dax" to "8 heavy daxes",
            "8 dax + 3 dax" to "8 heavy daxes + 3 heavy daxes",
            "8 dax * 3 blips" to "8 heavy daxes × 3 blips",
        )
    }

    @Test
    fun `the dimensions choose another reading`() {
        assertMeanings(
            "8 dax in dollops" to "8 wet daxes → dollops",
            "1/2 dax in dollops" to "(1 ÷ 2) wet daxes → dollops",
            "8 dax + 3 dollops" to "8 wet daxes + 3 dollops",
            "8 dax + 3 dax in dollops" to "8 wet daxes + 3 wet daxes → dollops",
            "3 dollops at ¤2/dax" to "3 dollops × 2 FRB/wet dax",
        )
    }

    @Test
    fun `a word for a quotient and a conversion makes the usual quotient`() {
        assertMeanings(
            "3 zorks for 2 FRB wo zork wo drecks" to "3 zorks × 2 FRB/zork → drecks",
            "3 glims for 2 FRB wo glim wo drecks" to "3 glims × 2 FRB/glim → drecks",
            "3 zorks for 2 blips wo zork wo bloops" to "3 zorks × 2 blips/zork → bloops",
            "3 blips for 2 zorks wo blips wo zorkling" to "3 blips ÷ 2 zorks → blips/zorkling",
        )
    }

    @Test
    fun `a point on a scale has no multiples, so another reading is taken`() {
        assertMeanings(
            "8 swig" to "8 swelters",
            "8 swig + 3 swig" to "8 swelters + 3 swelters",
            "8 swig/zork * 3 zorks" to "8 swelters/zork × 3 zorks",
            "8 swig * 2" to "8 fizzles × 2",
            "8 swig / 2 zorks" to "8 fizzles ÷ 2 zorks",
            "2 blips * 8 swig" to "2 blips × 8 fizzles",
            "(8 swig)^2" to "(8 fizzles)^2",
            "squareroot((8 swig)^2)" to "squareroot((8 fizzles)^2)",
            "8 swig + 10%" to "8 fizzles + 10% × 8 fizzles",
        )
        assertFailures(
            Reason.IncompatibleUnits,
            "8 swelters * 2" to "8 swelters * 2",
            "squareroot(8 swelters)" to "squareroot(8 swelters)",
            "-(8 swelters + 3 swelters)" to "-(8 swelters + 3 swelters)",
        )
        assertEquals(emptyList<String>(), ambiguousWordsIn("8 swig * 2"))
    }

    @Test
    fun `the error is that of the first reading`() {
        assertFailures(Reason.IncompatibleUnits, "8 dax in blips" to "8 dax in blips")
    }

    @Test
    fun `a price keeps the first reading if it fits`() {
        assertMeanings("5 glims at 3 dax/glim" to "5 glims × 3 heavy daxes/glim")
    }

    @Test
    fun `words whose other readings survive are listed`() {
        assertEquals(listOf("dax: heavy-dax of heavy-dax, wet-dax"), ambiguousWordsIn("8 dax"))
        assertEquals(emptyList<String>(), ambiguousWordsIn("8 dax in dollops"))
        assertEquals(
            listOf("dax: heavy-dax of heavy-dax, wet-dax", "dax: heavy-dax of heavy-dax, wet-dax"),
            ambiguousWordsIn("8 dax + 3 dax"),
        )
        assertEquals(listOf("dax: heavy-dax of heavy-dax, wet-dax"), ambiguousWordsIn("8 dax * (3 dax in dollops)"))
    }

    @Test
    fun `a choice forces a reading`() {
        val (heavy, wet) = wordsIn("8 dax").single().options

        assertEquals("8 wet daxes", readWith(ReadingChoice(Span(2, 5), wet), "8 dax"))
        assertEquals("8 heavy daxes", readWith(ReadingChoice(Span(2, 5), heavy), "8 dax"))
        assertEquals("8 wet daxes + 3 wet daxes", readWith(ReadingChoice(Span(10, 13), wet), "8 dax + 3 dax"))
        assertEquals("IncompatibleUnits", readWith(ReadingChoice(Span(2, 5), wet), "8 dax in glims"))
    }

    @Test
    fun `a choice keeps the other options`() {
        val wet = wordsIn("8 dax").single().options.last()
        val result = InventedWorld.parse("8 dax * 3 dax", choices = listOf(ReadingChoice(Span(2, 5), wet)))

        assertEquals(
            listOf("dax: wet-dax of heavy-dax, wet-dax", "dax: heavy-dax of heavy-dax, wet-dax"),
            describe(result, "8 dax * 3 dax"),
        )
    }

    @Test
    fun `a preferred reading comes first among those that fit`() {
        val (heavy, wet) = wordsIn("8 dax").single().options
        val unrelated = (heavy as UnitReading).copy(count = 7.toBigDecimal())

        fun read(text: String, vararg preferred: Reading) =
            InventedWorld.parse(text, preferred = preferred.toList()) as ParseResult.Success

        assertEquals("8 wet daxes", InventedWorld.print(read("8 dax", unrelated, wet).tree))
        assertEquals("8 wet daxes", InventedWorld.print(read("8 dax", wet, heavy).tree))
        assertEquals("8 heavy daxes", InventedWorld.print(read("8 dax", heavy, wet).tree))
        assertEquals(
            "8 wet daxes",
            InventedWorld.print(read("8 dax", wet, heavy, wet).tree),
            "the most used reading counts",
        )
        assertEquals("8 heavy daxes → glims", InventedWorld.print(read("8 dax in glims", wet).tree))
        assertEquals("8 wet daxes → dollops", InventedWorld.print(read("8 dax in dollops", heavy).tree))
        assertEquals(listOf("dax: wet-dax of wet-dax, heavy-dax"), describe(read("8 dax", wet), "8 dax"))
    }

    @Test
    fun `a reading with which the result needs fewer units is likelier`() {
        // The second reading of the word cancels the unit in the denominator.
        assertMeanings("8 dax / 2 dollops" to "8 wet daxes ÷ 2 dollops")
        assertMeanings("8 dax / 2 zorks" to "8 heavy daxes ÷ 2 zorks")
        // It is one hint among others: 3 × 0.6² against 1.5, and with the uses against 1.5 + uses.
        val heavy = wordsIn("8 dax").single().options.first()
        val used = InventedWorld.parse("8 dax / 2 dollops", preferred = listOf(heavy)) as ParseResult.Success
        assertEquals("8 heavy daxes ÷ 2 dollops", InventedWorld.print(used.tree))
    }

    @Test
    fun `a choice for another text is ignored`() {
        val wet = wordsIn("8 dax").single().options.last()

        assertEquals("8 blips", readWith(ReadingChoice(Span(2, 7), wet), "8 blips"))
        assertEquals("8 heavy daxes", readWith(ReadingChoice(Span(1, 4), wet), "8 dax"))
        assertEquals("8", readWith(ReadingChoice(Span(20, 30), wet), "8"))
    }

    @Test
    fun `a name of several places is an ambiguous word`() {
        assertMeanings(
            "9:00 twin" to "Dudeka 30, 2026, 9:00 early Twin, Up",
            "now in twin" to "Dudeka 29, 2026, 9:36 late home → Twin, Up",
            "now in twin, down" to "Dudeka 29, 2026, 9:36 late home → Twin, Down",
        )
        assertEquals(listOf("twin: Twin, Up of Twin, Up, Twin, Down"), ambiguousWordsIn("now in twin"))
        assertEquals(emptyList<String>(), ambiguousWordsIn("now in twin, down"))
        assertEquals(2, ambiguousWordsIn("9:00 twin in twin").size)
    }

    @Test
    fun `the user decides which place a name means, separately for every word`() {
        val query = "9:00 twin in twin"
        val (up, down) = wordsIn("now in twin").single().options
        val picked = InventedWorld.parse(query, choices = listOf(ReadingChoice(Span(13, 17), down)))
        val preferred = InventedWorld.parse(query, preferred = listOf(down, up))
        val other = listOf(ReadingChoice(Span(7, 10), down))

        assertEquals(
            listOf("twin: Twin, Up of Twin, Up, Twin, Down", "twin: Twin, Down of Twin, Up, Twin, Down"),
            describe(picked, query),
        )
        assertEquals(List(2) { "twin: Twin, Down of Twin, Down, Twin, Up" }, describe(preferred, query))
        assertEquals(
            listOf("twin: Twin, Up of Twin, Up, Twin, Down"),
            describe(InventedWorld.parse("now in twin", choices = other), "now in twin"),
        )
    }

    @Test
    fun `the line knows where it shows the name of an ambiguous place`() {
        val line = InventedWorld.lineOf("9:00 twin")
        val name = line.segments.single { it.source == Span(5, 9) }

        assertEquals("Twin, Up", line.text.substring(name.printed.start, name.printed.end))
    }

    @Test
    fun `the region puts its spelling first`() {
        val elsewhere = LocaleData("WW", decimalSeparator = '.', groupSeparator = ',', DateOrder.MonthFirst)

        assertEquals("8 zorks", InventedWorld.read("8 lap"))
        assertEquals("8 zorklets", InventedWorld.read("8 lap", elsewhere))
    }

    @Test
    fun `one word for several rules`() {
        assertMeanings(
            // The unit, the conversion and the division.
            "5 in in in" to "5 blips → blips",
            "5 in in 2 zorks" to "5 blips ÷ 2 zorks",
            // The conversion and the interval.
            "9:00 to far away" to "Dudeka 29, 2026, 9:00 early home → far away",
            "9:00 to 17:30 to zorklets" to "5:30 late − 9:00 early → zorklets",
            // The rate and the moment.
            "tomorrow at noon - now at noon" to "IncompatibleUnits: now at noon",
            // The word in a number and between two moments.
            "between sento and kvin zorks ago and now" to
                "Dudeka 29, 2026, 9:36 late home − (Dudeka 29, 2026, 9:36 late home − 105 zorks)",
            // Before a duration, and inside a phrase.
            "3 zorks from now" to "Dudeka 29, 2026, 9:36 late home + 3 zorks",
            "from now to tomorrow" to "Dudeka 30, 2026 − Dudeka 29, 2026, 9:36 late home",
        )
    }

    private fun wordsIn(text: String): List<AmbiguousWord> =
        (InventedWorld.parse(text) as ParseResult.Success).ambiguousWords

    private fun ambiguousWordsIn(text: String): List<String> = describe(InventedWorld.parse(text), text)

    private fun describe(result: ParseResult, text: String): List<String> =
        (result as ParseResult.Success).ambiguousWords.map { word ->
            val options = word.options.joinToString { it.name }
            "${text.substring(word.span.start, word.span.end)}: ${word.selected.name} of $options"
        }

    private val Reading.name: String
        get() = when (this) {
            is UnitReading -> factors.single().unit.id
            is ZoneReading -> name
            is WordReading -> id
        }

    private fun readWith(choice: ReadingChoice, text: String): String =
        when (val result = InventedWorld.parse(text, choices = listOf(choice))) {
            is ParseResult.Success -> InventedWorld.print(result.tree)
            is ParseResult.Failure -> result.error.reason.toString()
        }

    @Test
    fun `a unit before a number takes every number`() {
        assertMeanings(
            "¤2.5 milion" to "2,500,000 FRB",
            "¤1 1/2" to "(1 + 1 ÷ 2) FRB",
            "¤½" to "(1 ÷ 2) FRB",
            "¤kvin" to "5 FRB",
            "¤(2 + 3)" to "(2 + 3) FRB",
            "¤squareroot(16)" to "squareroot(16) FRB",
            "¤-5" to "−5 FRB",
            "¤60/4 zorks" to "60 FRB ÷ 4 zorks",
            "¤2.5 milion/zork" to "2,500,000 FRB/zork",
            "5 glims - ¤0 / 1 frobling * 1 glim" to "5 glims − 0 FRB ÷ 1 frobling × 1 glim",
        )
    }
}
