package net.akazakov.unitcast.parser.core

import net.akazakov.unitcast.parser.core.TinyWorld.assertMeanings
import net.akazakov.unitcast.parser.core.language.RoleWord
import net.akazakov.unitcast.parser.core.language.WordRole
import net.akazakov.unitcast.parser.core.rule.ContextRule
import net.akazakov.unitcast.parser.core.rule.ConversionPart
import net.akazakov.unitcast.parser.core.rule.RulePart
import net.akazakov.unitcast.parser.core.tree.Binary
import net.akazakov.unitcast.parser.core.tree.Quantity
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows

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
            "¤5k" to "5000 blips",
            "¤5M" to "5,000,000 blips",
            "5k" to "5000",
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
            "5M blips + 5k blips" to "5,000,000 blips + 5000 blips",
            "5M / 2 blips" to "5 zorks ÷ 2 blips",
            "5M -> zorks" to "5 zorks → zorks",
            "5k" to "5000",
            "5 k" to "5000",
        )
    }

    @Test
    fun `some units also stand before their number, or only there`() {
        assertMeanings(
            "BLP 5" to "5 blips",
            "blp5k" to "5000 blips",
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
            "root 4" to "Syntax: root",
        )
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
        assertThrows<IllegalArgumentException> { TinyWorld.parserWith(listOf(rule)) }
        assertThrows<IllegalArgumentException> { TinyWorld.parserWith(emptyList(), language) }
        assertThrows<IllegalArgumentException> { TinyWorld.parserWith(listOf(rule, rule), language) }
    }

    private fun ruleOf(id: String, vararg parts: RulePart): ContextRule = object : ContextRule {
        override val id = id
        override val parts = parts.toList()
    }
}
