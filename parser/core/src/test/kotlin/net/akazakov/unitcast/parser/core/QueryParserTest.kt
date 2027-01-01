package net.akazakov.unitcast.parser.core

import net.akazakov.unitcast.parser.core.TinyWorld.assertMeanings
import net.akazakov.unitcast.parser.core.catalog.Reading
import net.akazakov.unitcast.parser.core.catalog.UnitReading
import net.akazakov.unitcast.parser.core.language.RoleWord
import net.akazakov.unitcast.parser.core.language.WordRole
import net.akazakov.unitcast.parser.core.rule.ContextRule
import net.akazakov.unitcast.parser.core.rule.ConversionPart
import net.akazakov.unitcast.parser.core.rule.RulePart
import net.akazakov.unitcast.parser.core.tree.Binary
import net.akazakov.unitcast.parser.core.tree.Quantity
import net.akazakov.unitcast.parser.core.tree.hasSameMeaningAs
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import java.time.Instant
import java.time.ZoneOffset

/** The grammar without any context rule. */
class QueryParserTest {
    @Test
    fun `operators bind as in mathematics`() {
        assertMeanings(
            "1 + 2 * 3" to "1 + 2 × 3",
            "(1 + 2) * 3" to "(1 + 2) × 3",
            "8 - 3 - 2" to "8 − 3 − 2",
            "8 - (3 - 2)" to "8 − (3 − 2)",
            "8 / 4 / 2" to "8 ÷ 4 ÷ 2",
            "8 : 4" to "8 ÷ 4",
            "8 : (4 - 2)" to "8 ÷ (4 − 2)",
            "2^3^2" to "2^(3^2)",
            "(2^3)^2" to "(2^3)^2",
            "-2^2" to "−(2^2)",
            "2**3" to "2^3",
            "(-2)^2" to "(−2)^2",
            "2^-1" to "2^(−1)",
            "2 * -3" to "2 × (−3)",
            "+5" to "5",
            "3! + 2²" to "3! + 2^2",
        )
    }

    @Test
    fun `words of the language pack are operators`() {
        assertMeanings("1 plus 2" to "1 + 2", "6 shared among 3" to "6 ÷ 3", "3 squared" to "3^2")
    }

    @Test
    fun `units follow a number or its exponent`() {
        assertMeanings(
            "5 blips" to "5 blips",
            "1 blips" to "1 blip",
            "2^3 blips" to "(2^3) blips",
            "¤5" to "5 blips",
            "¤5z" to "5000 blips",
            "¤5M" to "5,000,000 blips",
            "5z" to "5000",
            "2 heap of blips" to "40 blips",
        )
    }

    @Test
    fun `a suffix multiplies next to a unit, unless it is a unit of the same kind`() {
        assertMeanings(
            "5M" to "5 zorks",
            "5M blips" to "5,000,000 blips",
            "5 LOTS blips" to "5,000,000 blips",
            "5M¤" to "5,000,000 blips",
            "BLP 5M" to "5,000,000 blips",
            "5M zorks" to "Syntax: zorks",
            "5M blips + 5z blips" to "5,000,000 blips + 5000 blips",
            "5M / 2 blips" to "5 zorks ÷ 2 blips",
            "5M -> zorks" to "5 zorks → zorks",
            "5z" to "5000",
            "5 z" to "5000",
        )
    }

    @Test
    fun `some units also stand before their number, or only there`() {
        assertMeanings(
            "BLP 5" to "5 blips",
            "blp5z" to "5000 blips",
            "5blp" to "5 blips",
            "BLP 5/zork" to "5 blips/zork",
            "BLP10/BLP5" to "10 blips ÷ 5 blips",
            "BLP 10 / BLP 5" to "10 blips ÷ 5 blips",
            "3 zorks * BLP5/zork" to "3 zorks × 5 blips/zork",
            "3 zorks/BLP^2" to "3 zorks/blip^2",
            "bl.500" to "500 blips",
            "500 Bl." to "500 blips",
            "Z/5" to "5 zorks",
            "5 Z" to "5 blips",
            "5 blips/z/5" to "5 blips/blip ÷ 5",
            "5 blips Z/" to "Syntax: Z",
            "blips 5" to "Syntax: blips",
        )
    }

    @Test
    fun `units have exponents, products and quotients`() {
        assertMeanings(
            "5 blips/zork" to "5 blips/zork",
            "5 blip^2" to "5 blips^2",
            "5 blip2" to "5 blips^2",
            "5 blip²/zork^2" to "5 blips^2/zork^2",
            "5 blip^-1" to "5/blip",
            "5 cubic blips" to "5 blips^3",
            "5 blips squared" to "5 blips^2",
            "5 blip*zork" to "5 blip×zorks",
            "5/zork" to "5/zork",
            "5/zork/blip" to "5/zork/blip",
            "5/zork*blip" to "5 blips/zork",
            "5/(zork*blip)" to "5/zork/blip",
            "5/heap of blips" to "Syntax: heap",
            "5 blips/(zork*blip)" to "5 blips/zork/blip",
        )
    }

    @Test
    fun `a unit after a slash divides everything before it`() {
        assertMeanings(
            "(5 blips + 3 blips)/zork" to "(5 blips + 3 blips)/zork",
            "(5 blips + 3 blips)/zork/blip" to "(5 blips + 3 blips)/zork/blip",
            "(5 blips)/zork" to "5 blips/zork",
            "(5 + 3)/zork" to "(5 + 3)/zork",
            "300 blips / 2 / zork" to "(300 blips ÷ 2)/zork",
            "300 blips / (2/zork)" to "300 blips ÷ (2/zork)",
            "300 blips / ((2 blips + 1 blip)/zork)" to "300 blips ÷ ((2 blips + 1 blip)/zork)",
            "5 blips + 3 blips/zork" to "IncompatibleUnits: 5 blips + 3 blips/zork",
            "(5 blips + 3 blips)/zork + 1 blip/zork" to "(5 blips + 3 blips)/zork + 1 blip/zork",
        )
    }

    @Test
    fun `the arrow converts the whole value`() {
        assertMeanings(
            "5 blips + 3 blips -> blips" to "5 blips + 3 blips → blips",
            "5 blips/zork → zork/blip" to "5 blips/zork → zorks/blip",
            "5/zork -> zork^-1" to "5/zork → zork^-1",
            "5/zork/blip -> zork^-1/blip" to "5/zork/blip → zork^-1/blip",
            "50 blips -> heap of blips" to "Syntax: heap of blips",
            "5 blips -> zorks" to "IncompatibleUnits: 5 blips -> zorks",
        )
    }

    @Test
    fun `functions check their arguments`() {
        assertMeanings(
            "root(4 blip^2) + 1 blip" to "root(4 blips^2) + 1 blip",
            "sine(1)" to "sine(1 whirl)",
            "biggest(1,234)" to "biggest(1, 234)",
            "biggest(5 blips; 3 blips)" to "biggest(5 blips, 3 blips)",
            "log2(8)" to "log2(8)",
            "pi * 2" to "pi × 2",
            "biggest(5 blips, 3)" to "IncompatibleUnits: biggest(5 blips, 3)",
            "sine(1 blip)" to "IncompatibleUnits: sine(1 blip)",
            "pick(5)" to "Syntax: pick(5)",
        )
    }

    @Test
    fun `a function without parentheses takes the next value`() {
        assertMeanings(
            "root 4" to "root(4)",
            "root4" to "root(4)",
            "root 4 + 5" to "root(4) + 5",
            "root 2^4" to "root(2^4)",
            "root -4" to "root(−4)",
            "-root 4" to "−root(4)",
            "2^root 4" to "2^root(4)",
            "root root 16" to "root(root(16))",
            "root 4 blip^2" to "root(4 blips^2)",
            "sine 3 twirls" to "sine(3 twirls)",
            "biggest 4" to "Syntax: biggest",
            "root" to "Incomplete: root",
            "root 4 5" to "MissingOperator: 5",
        )
    }

    @Test
    fun `a function of any number of values takes a list without parentheses`() {
        assertMeanings(
            "biggest 4 7" to "biggest(4, 7)",
            "biggest 4, 7, 5" to "biggest(4, 7, 5)",
            "biggest 4,7,5" to "biggest(4, 7, 5)",
            "biggest 50,100 150" to "biggest(50, 100, 150)",
            "biggest 1,000 2,500" to "biggest(1000, 2500)",
            "biggest 5 blips, 3 blips" to "biggest(5 blips, 3 blips)",
            "biggest 4 7 + 1" to "biggest(4, 7) + 1",
            "biggest 4 7 -1" to "biggest(4, 7) − 1",
            "biggest 4, 7, -1" to "biggest(4, 7, −1)",
            "biggest 4,7 /2,000" to "biggest(4, 7) ÷ 2000",
            "biggest 4,7/(2,000)" to "biggest(4, 7) ÷ 2000",
            "biggest 4,7!-2,000" to "biggest(4, 7!) − 2000",
            "biggest 1e+2,200,300" to "biggest(1e+2, 200, 300)",
            "biggest 2,1e-3,5" to "biggest(2, 1e-3, 5)",
            "biggest 4,7z+2,000" to "biggest(4, 7000) + 2000",
            "biggest 4,7z-2,000" to "biggest(4, 7000) − 2000",
            "biggest 4,7 : 2,000" to "biggest(4, 7) ÷ 2000",
            "biggest 4,7 – 2,000" to "biggest(4, 7) − 2000",
            "biggest 4,7 · 2,000" to "biggest(4, 7) × 2000",
            "biggest 4, 7 plus 5" to "biggest(4, 7) + 5",
            "pick 5 2" to "Syntax: pick",
        )
    }

    @Test
    fun `a unit without a number stands for one next to a multiplication`() {
        assertMeanings(
            "5 * blip" to "5 × 1 blip",
            "blip * 5" to "1 blip × 5",
            "blip + 5 blips" to "Syntax: blip",
        )
    }

    @Test
    fun `a number directly before a constant or a function multiplies it`() {
        assertMeanings(
            "2pi" to "2 × pi",
            "2 pi blips" to "(2 × pi) blips",
            "2 root(9)" to "2 × root(9)",
            "2 root 9" to "2 × root(9)",
            "2pi root(9)" to "2 × pi × root(9)",
            "1/2pi" to "1 ÷ (2 × pi)",
            "2pi^2" to "2 × pi^2",
            "-2pi" to "−(2 × pi)",
            "sine(2pi / 3)" to "sine((2 × pi ÷ 3) whirls)",
            "2 pi(3)" to "MissingOperator: (",
            "2^2pi" to "MissingOperator: pi",
            "(1 + 2) pi" to "MissingOperator: pi",
            "5 blips pi" to "MissingOperator: pi",
        )
    }

    @Test
    fun `several signs of a factorial are one operator`() {
        assertMeanings(
            "5!!" to "5!!",
            "5! !!" to "5!!!",
            "(5!)!" to "(5!)!",
            "(5!!)!!!" to "(5!!)!!!",
            "-5!!" to "−5!!",
            "5!!^2" to "5!!^2",
        )
        assertFalse(TinyWorld.treeOf("5!!").hasSameMeaningAs(TinyWorld.treeOf("(5!)!")))
        assertFalse(TinyWorld.treeOf("5!!").hasSameMeaningAs(TinyWorld.treeOf("5!")))
    }

    @Test
    fun `some words only mean a unit next to a quantity of its kind`() {
        assertMeanings(
            "5 tick" to "5 zorks",
            "3 whirls + 5 tick" to "3 whirls + 5 twirls",
            "5 tick + 3 whirls" to "5 twirls + 3 whirls",
            "3 whirls - (5 tick + 1 tick)" to "3 whirls − (5 twirls + 1 twirl)",
            "arcsine(1) + 5 tick" to "arcsine(1) + 5 twirls",
            "3 whirls -> tick" to "3 whirls → twirls",
            "3 whirls / 5 tick" to "3 whirls ÷ 5 zorks",
            "3 whirls/tick" to "3 whirls/zork",
            "sine(5 tick)" to "IncompatibleUnits: sine(5 tick)",
            "3 + 5 tick" to "IncompatibleUnits: 3 + 5 tick",
            "3 blips + 5 tick" to "IncompatibleUnits: 3 blips + 5 tick",
            "biggest(3 whirls; 5 tick)" to "IncompatibleUnits: biggest(3 whirls; 5 tick)",
            "3 -> tick" to "IncompatibleUnits: 3 -> tick",
        )
    }

    @Test
    fun `a plain number has a unit where only an angle fits`() {
        assertMeanings(
            "25 -> twirls" to "25 whirls → twirls",
            "25 -> whirls" to "25 twirls → whirls",
            "pi / 2 -> twirls" to "(pi ÷ 2) whirls → twirls",
            "arcsine(1) -> twirls" to "arcsine(1) → twirls",
            "3 twirls + 1" to "3 twirls + 1 twirl",
            "1 - 3 twirls" to "1 twirl − 3 twirls",
            "biggest(3 twirls; pi)" to "biggest(3 twirls, pi whirls)",
            "25 -> blips" to "IncompatibleUnits: 25 -> blips",
        )
    }

    @Test
    fun `a number directly after some names is the last argument`() {
        assertMeanings(
            "log3(9)" to "log3(9)",
            "log(9, 3)" to "log3(9)",
            "log₃(9)" to "log3(9)",
            "log_1.5 9" to "log1.5(9)",
            "log 9" to "log10(9)",
            "tenlog(9)" to "log10(9)",
            "log(9, 1 + 2)" to "log(9, 1 + 2)",
            "log3(9, 3)" to "Syntax: log3(9, 3)",
            "tenlog(9, 3)" to "Syntax: tenlog(9, 3)",
            "log3" to "Incomplete: 3",
        )
    }

    @Test
    fun `the angle of a function only has a unit where it is a number`() {
        assertMeanings(
            "arcsine(1)" to "arcsine(1)",
            "arcsine(1) twirls" to "arcsine(1) → twirls",
            "arcsine(1) * 2" to "arcsine(1) × 2",
            "arcsine(1) + 3 twirls" to "arcsine(1) + 3 twirls",
            "sine(arcsine(1))" to "sine(arcsine(1))",
            "5 blips * arcsine(1)" to "5 blips × arcsine(1)",
            "arcsine(1) / arcsine(2)" to "arcsine(1) ÷ arcsine(2)",
            "arcsine(1) + 1" to "(arcsine(1) → whirls) + 1",
            "arcsine(1) * 2 + 1" to "(arcsine(1) → whirls) × 2 + 1",
            "nearest(arcsine(1)) + 1" to "nearest(arcsine(1) → whirls) + 1",
            "arcsine(1) * 2 / pi" to "(arcsine(1) → whirls) × 2 ÷ pi",
            "1 / arcsine(1)" to "1 ÷ (arcsine(1) → whirls)",
            "arcsine(1) * arcsine(2)" to "(arcsine(1) → whirls) × (arcsine(2) → whirls)",
            "(arcsine(1) -> twirls) + 1" to "(arcsine(1) → twirls) + 1",
            "root(arcsine(1))" to "root(arcsine(1) → whirls)",
            "arcsine(1) blips" to "IncompatibleUnits: arcsine(1) blips",
        )
    }

    @Test
    fun `the user decides about the unit of an angle, but pi counts its own`() {
        val twirls = UnitReading(twirl)

        fun lineOf(text: String, choices: List<ReadingChoice> = emptyList(), vararg preferred: UnitReading): String {
            val scores: Map<Reading, Double> =
                preferred.reversed().withIndex().associate { (index, reading) -> reading to 2.0 * (index + 1) }
            val query = Query(text, TinyWorld.locale, Instant.EPOCH, ZoneOffset.UTC, choices, scores)
            val result = TinyWorld.parserWith(emptyList()).parse(query) as ParseResult.Success
            val words = result.ambiguousWords.joinToString {
                "${text.substring(it.span.start, it.span.end)}: ${it.options.size}"
            }
            return TinyWorld.print(result.tree) + if (words.isEmpty()) "" else " | $words"
        }

        assertEquals("sine(1 whirl) | sine: 2", lineOf("sine(1)"))
        assertEquals("sine(1 twirl) | sine: 2", lineOf("sine(1)", emptyList(), UnitReading(blip), twirls))
        assertEquals("sine((pi ÷ 2) whirls) | sine: 2", lineOf("sine(pi / 2)", emptyList(), twirls))
        assertEquals("sine(pi twirls) | sine: 2", lineOf("sine(pi)", listOf(ReadingChoice(Span(0, 4), twirls))))
        assertEquals("sine(1 whirl)", lineOf("sine(1 whirl)", emptyList(), twirls))
        assertEquals("arcsine(1)", lineOf("arcsine(1)", emptyList(), twirls))
        assertEquals("(arcsine(1) → twirls) + 1 | arcsine: 2", lineOf("arcsine(1) + 1", emptyList(), twirls))
        assertEquals("(arcsine(1) → whirls) ÷ pi | arcsine: 2", lineOf("arcsine(1) / pi", emptyList(), twirls))
        assertEquals("5 whirls → twirls | : 2", lineOf("5 -> twirls", emptyList(), twirls))
        assertEquals("5 twirls → whirls | : 2", lineOf("5 -> whirls", emptyList(), UnitReading(whirl)))
        assertEquals("5 twirls → twirls | : 2", lineOf("5 -> twirls", listOf(ReadingChoice(Span(1, 1), twirls))))
    }

    @Test
    fun `the comma can be a decimal separator`() {
        assertMeanings(
            "1,5 blips" to "1,5 blips",
            "biggest(1,5; 2)" to "biggest(1,5; 2)",
            locale = TinyWorld.commaLocale,
        )
    }

    @Test
    fun `errors name the part to blame`() {
        assertMeanings(
            "5 gloop + 3 snark" to "UnknownWord: gloop",
            "1,23 gloop" to "InvalidNumber: 1,23",
            "gloop 1,23" to "UnknownWord: gloop",
            "5 3" to "MissingOperator: 3",
            "5 blips (3)" to "MissingOperator: (",
            "* 5" to "Syntax: *",
            "5 ) 3" to "Syntax: )",
            "5 # 3" to "Syntax: #",
            "5 blips + 3 zorks" to "IncompatibleUnits: 5 blips + 3 zorks",
            "1 + (5 blips - 3) * 2" to "IncompatibleUnits: 5 blips - 3",
            "2^(1 blip)" to "IncompatibleUnits: 2^(1 blip)",
        )
    }

    @Test
    fun `a query that goes on is incomplete`() {
        assertMeanings(
            "" to "Incomplete: ",
            "=" to "Incomplete: ",
            "5 +" to "Incomplete: +",
            "(5" to "Incomplete: 5",
            "5 blips/" to "Incomplete: /",
            "5 blips ->" to "Incomplete: ->",
            "biggest(5," to "Incomplete: ,",
            "2 heap of" to "Incomplete: heap of",
            "5 blips + 3 zorks +" to "Incomplete: +",
        )
    }

    @Test
    fun `the tree says where its parts come from`() {
        val tree = TinyWorld.treeOf(" 5 blips/zork * ( 3 + 4 )") as Binary
        val quantity = tree.left as Quantity

        assertEquals(Span(1, 23), tree.span)
        assertEquals(Span(1, 13), quantity.span)
        assertEquals(Span(1, 2), quantity.magnitude.span)
        assertEquals(listOf(Span(3, 8), Span(9, 13)), quantity.unit.factors.map { it.span })
        assertEquals(Span(18, 23), tree.right.span)
    }

    @Test
    fun `long and deep queries have bounds`() {
        val parentheses = "(".repeat(500)

        assertMeanings(parentheses to "TooComplex: $parentheses")
        assertTrue(TinyWorld.read("1" + "+1".repeat(499)).startsWith("1 + 1"))
        assertTrue(TinyWorld.read("2" + "^2".repeat(499)).startsWith("TooComplex"))
    }

    @Test
    fun `rules and roles belong together`() {
        val become = WordRole("become")
        val language = TinyLanguage(roles = listOf(RoleWord("becomes", become)))
        val rule = ruleOf("become", ConversionPart(become))

        val result = TinyWorld.parserWith(listOf(rule), language).parse(TinyWorld.query("5 blips becomes blips"))

        assertEquals("5 blips → blips", TinyWorld.print((result as ParseResult.Success).tree))
        assertThrows<IllegalArgumentException> { TinyWorld.parserWith(emptyList(), language) }
        assertThrows<IllegalArgumentException> { TinyWorld.parserWith(listOf(rule, rule), language) }
    }

    private fun ruleOf(id: String, vararg parts: RulePart): ContextRule = object : ContextRule {
        override val id = id
        override val parts = parts.toList()
    }
}
