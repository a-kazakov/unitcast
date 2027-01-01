package net.akazakov.unitcast.parser.rules

import net.akazakov.unitcast.parser.core.ParseResult
import net.akazakov.unitcast.parser.core.Query
import net.akazakov.unitcast.parser.core.QueryParser
import net.akazakov.unitcast.parser.core.ReadingChoice
import net.akazakov.unitcast.parser.core.Span
import net.akazakov.unitcast.parser.core.catalog.Reading
import net.akazakov.unitcast.parser.core.language.LanguagePack
import net.akazakov.unitcast.parser.core.language.LanguageWords
import net.akazakov.unitcast.parser.core.language.NumberWord
import net.akazakov.unitcast.parser.core.language.NumberWordKind
import net.akazakov.unitcast.parser.core.language.RoleWord
import net.akazakov.unitcast.parser.core.language.WordRole
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import java.math.BigDecimal
import java.time.Instant

/**
 * Words that mean something else in another active language. North and South share the words of the invented language,
 * and each of them has some more:
 *
 * | Word | North | South |
 * |---|---|---|
 * | `gad` | zork | zorklet |
 * | `mul` | a thousand | a million |
 * | `vu` | zork | `at` |
 * | `pa` | `per` | `by` |
 * | `tik` | zorkling | zorkling |
 * | `nord` | zorkling | |
 * | `sud` | | zorkling |
 * | `grik` | zorklet or whirl | |
 */
class TwoLanguagesTest {
    private class Words(
        override val code: String,
        role: RoleWord,
        thousands: String,
        more: List<RoleWord> = emptyList(),
    ) : LanguageWords by InventedLanguage {
        override val roles = InventedLanguage.roles + role + more
        override val numberWords =
            InventedLanguage.numberWords +
                listOf("mul", "lim").map { NumberWord(it, BigDecimal(thousands), NumberWordKind.Scale) }
    }

    private class Pack(override val languages: List<LanguageWords>) : LanguagePack by InventedLanguage

    private val north = Words("north", RoleWord("pa", WordRole("per")), thousands = "1000")
    private val south = Words(
        "south",
        RoleWord("pa", WordRole("by")),
        thousands = "1000000",
        listOf(RoleWord("vu", WordRole("at"))),
    )
    private val catalog = catalogWith(
        LanguageUnit("north", "gad", "zork"),
        LanguageUnit("south", "gad", "zorklet"),
        LanguageUnit("north", "vu", "zork"),
        LanguageUnit("north", "lim", "zork"),
        LanguageUnit("south", "lim", "zork"),
        LanguageUnit("north", "tik", "zorkling"),
        LanguageUnit("south", "tik", "zorkling"),
        LanguageUnit("north", "nord", "zorkling"),
        LanguageUnit("south", "sud", "zorkling"),
        LanguageUnit("north", "grik", "zorklet"),
        LanguageUnit("north", "grik", "whirl"),
    )
    private val northFirst = QueryParser(catalog, Pack(listOf(north, south)), contextRules)
    private val southFirst = QueryParser(catalog, Pack(listOf(south, north)), contextRules)

    private fun QueryParser.read(
        text: String,
        choices: List<ReadingChoice> = emptyList(),
        preferred: Map<Reading, Double> = emptyMap(),
        seen: List<ReadingChoice> = emptyList(),
        languages: Map<String, Double> = emptyMap(),
    ): ParseResult {
        val now = Instant.parse("2026-12-30T05:36:00Z")
        return parse(
            Query(text, InventedWorld.locale, now, InventedZones.home, choices, preferred, seen, languages),
        )
    }

    private val ParseResult.line: String
        get() = when (this) {
            is ParseResult.Success -> InventedWorld.print(tree)
            is ParseResult.Failure -> error.reason.toString()
        }

    private val ParseResult.words get() = (this as ParseResult.Success).ambiguousWords
    private val ParseResult.languages get() = (this as ParseResult.Success).languages

    /** The lines of the readings of each ambiguous word, the current one first. */
    private fun QueryParser.menus(text: String): List<String> = read(text).words.map { word ->
        val lines = (listOf(word.selected) + (word.options - word.selected))
            .map { read(text, listOf(ReadingChoice(word.span, it))).line }
        text.substring(word.span.start, word.span.end) + ": " + lines.joinToString(" / ")
    }

    @Test
    fun `a unit after in is the target although it is a thousand as well`() {
        assertEquals("1 zorklet → zorks", northFirst.read("grik in lim").line)
    }

    @Test
    fun `the first language decides if nothing else does`() {
        val expected = listOf(
            Triple("5 gad", "5 zorks", "5 zorklets"),
            Triple("5 mul glims", "5000 glims", "5,000,000 glims"),
            Triple("1 vu 2 zorklets", "1 zork + 2 zorklets", "1 × 2 zorklets"),
            Triple("1vu2zorklets", "1 zork + 2 zorklets", "1 × 2 zorklets"),
            Triple("60 pa 2 zorklets", "60 ÷ 2 zorklets", "60 × 2 zorklets"),
        )
        assertEquals(
            expected,
            expected.map { (text) ->
                Triple(text, northFirst.read(text).line, southFirst.read(text).line)
            },
        )
    }

    @Test
    fun `the other words of the query go before everything else`() {
        val gad = readingOf("zorklet")
        listOf(northFirst, southFirst).forEach { parser ->
            assertEquals("5 zorks + 3 zorklings", parser.read("5 gad 3 nord").line)
            assertEquals("5 zorklets + 3 zorklings", parser.read("5 gad 3 sud").line)
            assertEquals(
                "5 zorks + 3 zorklings",
                parser.read("5 gad 3 nord", preferred = mapOf(gad to 1.0), languages = mapOf("south" to 1.0)).line,
            )
            assertEquals("5000 zorklings", parser.read("5 mul nord").line)
            assertEquals("5,000,000 zorklings", parser.read("5 mul sud").line)
            // The first one may say nothing, and a word of both is no evidence.
            assertEquals("5,000,000 zorklets + 3 zorklings", parser.read("5 mul gad 3 sud").line)
        }
        assertEquals("5 zorks + 3 zorklings", northFirst.read("5 gad 3 tik").line)
        assertEquals("5 zorklets + 3 zorklings", southFirst.read("5 gad 3 tik").line)
    }

    @Test
    fun `a meaning that does not fit is none, whatever the evidence says`() {
        assertEquals("5 zorks ÷ 2 zorklings", northFirst.read("5 zorks vu 2 sud").line)
        assertEquals("60 glims ÷ 2 zorklings", southFirst.read("60 glims pa 2 sud").line)
    }

    @Test
    fun `otherwise the uses of the meaning and of the language decide`() {
        val (zork, zorklet) = listOf("zork", "zorklet").map(::readingOf)
        fun gad(parser: QueryParser, uses: Map<Reading, Double>, languages: Map<String, Double> = emptyMap()) =
            parser.read("5 gad", preferred = uses, languages = languages).line

        // The second language counts half: (3 + uses) / 2 against 3.
        assertEquals("5 zorks", gad(northFirst, mapOf(zorklet to 2.9)))
        assertEquals("5 zorklets", gad(northFirst, mapOf(zorklet to 3.1)))
        assertEquals("5 zorks", gad(northFirst, mapOf(zork to 1.0, zorklet to 4.9)))
        assertEquals("5 zorklets", gad(northFirst, mapOf(zork to 1.0, zorklet to 5.1)))
        // Without a use of the meaning it goes after the language: 1.5 + uses against 3.
        assertEquals("5 zorks", gad(northFirst, emptyMap(), mapOf("south" to 1.4)))
        assertEquals("5 zorklets", gad(northFirst, emptyMap(), mapOf("south" to 1.6)))
        assertEquals("5 zorks", gad(southFirst, emptyMap(), mapOf("north" to 1.6)))
        assertEquals("5 zorks", gad(northFirst, mapOf(zork to 1.0), mapOf("south" to 2.4)))
        assertEquals("5 zorklets", gad(northFirst, mapOf(zork to 1.0), mapOf("south" to 2.6)))
    }

    @Test
    fun `a number and a unit need the same uses to win`() {
        val million = southFirst.read("5 mul glims").words.single().selected
        fun mul(uses: Double) = northFirst.read("5 mul glims", preferred = mapOf(million to uses)).line
        fun gad(uses: Double) = northFirst.read("5 gad", preferred = mapOf(readingOf("zorklet") to uses)).line

        assertEquals("5000 glims" to "5 zorks", mul(2.9) to gad(2.9))
        assertEquals("5,000,000 glims" to "5 zorklets", mul(3.1) to gad(3.1))
        // What the user has picked for one word says something about this word only.
        assertEquals("5 zorks", northFirst.read("5 gad", preferred = mapOf(million to 9.0)).line)
    }

    @Test
    fun `a number before the unit below the line is no unit`() {
        assertEquals("5 glims ÷ 1000 bloops", northFirst.read("5 glims per lim bloops").line)
        assertEquals("5 glims ÷ 1000 bloops", northFirst.read("5 glims / lim bloops").line)
        assertEquals("5 glims/zork", northFirst.read("5 glims per lim").line)
    }

    /** `lim` is also a unit in both languages, but before another unit it only fits as a number. */
    @Test
    fun `the score of a reading that does not fit the query says nothing`() {
        val thousand = northFirst.read("5 lim glims").words.single()
        val (own, other) = listOf(thousand.selected) + (thousand.options - thousand.selected)
        val unit = readingOf("zork")

        assertEquals("5000 glims", northFirst.read("5 lim glims", preferred = mapOf(unit to 20.0)).line)
        assertEquals("5,000,000 glims", southFirst.read("5 lim glims", preferred = mapOf(unit to 20.0)).line)
        listOf(0.0, 2.0, 20.0).forEach { uses ->
            val scores = mapOf(unit to uses, other to 3.1)
            assertEquals("5,000,000 glims", northFirst.read("5 lim glims", preferred = scores).line)
            assertEquals(
                "5000 glims",
                southFirst.read("5 lim glims", preferred = mapOf(unit to uses, own to 3.1)).line,
            )
        }
    }

    @Test
    fun `every word with two meanings has a menu, and a choice changes only this word`() {
        assertEquals(listOf("gad: 5 zorks / 5 zorklets"), northFirst.menus("5 gad"))
        assertEquals(listOf("gad: 5 zorklets / 5 zorks"), southFirst.menus("5 gad"))
        assertEquals(listOf("mul: 5000 glims / 5,000,000 glims"), northFirst.menus("5 mul glims"))
        assertEquals(listOf("vu: 1 zork + 2 zorklets / 1 × 2 zorklets"), northFirst.menus("1vu2zorklets"))
        assertEquals(listOf("pa: 60 ÷ 2 zorklets / 60 × 2 zorklets"), northFirst.menus("60 pa 2 zorklets"))
        assertEquals(
            listOf("mul: 5000 zorks / 5,000,000 zorks", "gad: 5000 zorks / 5000 zorklets"),
            northFirst.menus("5 mul gad"),
        )
        // Also if the query leaves no doubt.
        assertEquals(
            listOf("gad: 5 zorks + 3 zorklings / 5 zorklets + 3 zorklings"),
            southFirst.menus("5 gad 3 nord"),
        )
    }

    @Test
    fun `choices for several words work together`() {
        val text = "5 mul gad"
        val (mul, gad) = northFirst.read(text).words
        val choices = listOf(mul, gad).map { ReadingChoice(it.span, it.options.last()) }
        val picked = northFirst.read(text, choices)

        assertEquals("5,000,000 zorklets", picked.line)
        assertEquals(choices.map { it.reading }, picked.words.map { it.selected })
        assertEquals(listOf(mul, gad).map { it.options.toSet() }, picked.words.map { it.options.toSet() })
    }

    @Test
    fun `there is no menu if all meanings are equal, or if only one has a result`() {
        assertEquals(emptyList<String>(), northFirst.menus("5 tik"))
        assertEquals(emptyList<String>(), northFirst.menus("5 glims in glims"))
        assertEquals(emptyList<String>(), northFirst.menus("5 vu"))
        assertEquals(emptyList<String>(), northFirst.menus("5 nord"))
    }

    @Test
    fun `what the text meant earlier goes before the evidence and the scores`() {
        val zork = readingOf("zork")
        val seen = listOf(ReadingChoice(Span(2, 5), zork))

        assertEquals("5 zorks", southFirst.read("5 gad", seen = seen).line)
        assertEquals("5 zorks + 3 zorklings", southFirst.read("5 gad 3 sud", seen = seen).line)
        assertEquals("5 zorks", southFirst.read("5 gad", listOf(), mapOf(readingOf("zorklet") to 1.0), seen).line)
        val word = southFirst.read("5 mul glims").words.single()
        val million = listOf(ReadingChoice(word.span, word.selected))
        assertEquals("5,000,000 glims", northFirst.read("5 mul glims", seen = million).line)
    }

    @Test
    fun `the words without a doubt and the choices tell the languages of the query`() {
        assertEquals(setOf("north"), northFirst.read("5 nord").languages)
        assertEquals(emptySet<String>(), northFirst.read("5 tik").languages, "both know it")
        assertEquals(emptySet<String>(), northFirst.read("5 gad").languages)
        assertEquals(setOf("south"), northFirst.read("5 gad 3 sud").languages)
        val word = northFirst.read("5 gad").words.single()
        assertEquals(
            listOf(setOf("north"), setOf("south")),
            word.options.map { northFirst.read("5 gad", listOf(ReadingChoice(word.span, it))).languages },
        )
    }
}
