package net.akazakov.unitcast.parser.core.token

import net.akazakov.unitcast.parser.core.DateOrder
import net.akazakov.unitcast.parser.core.LocaleData
import net.akazakov.unitcast.parser.core.ParseError
import net.akazakov.unitcast.parser.core.Reason
import net.akazakov.unitcast.parser.core.Span
import net.akazakov.unitcast.parser.core.TinyLanguage
import net.akazakov.unitcast.parser.core.TinyWorld
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class TokenizerTest {
    private val language = TinyLanguage()
    private val names = language.functions.associateBy { it.phrase }
    private val tokenizer =
        Tokenizer(
            language.numberSyntax,
            language.ignoredEndings,
            names::get,
            { it.lowercase() == "bl" },
            { it == "pluso" },
        )

    @Test
    fun `letters, digits and signs are separate tokens`() {
        assertEquals("word(wum) number(5) word(qv) sign(/) word(q)", tokensOf("wum5qv/q"))
        assertEquals("number(8) sign(-) number(3)", tokensOf("8-3"))
        assertEquals("sign(#) sign(#) word(été)", tokensOf("## e\u0301te\u0301"))
        assertEquals("", tokensOf("  "))
    }

    @Test
    fun `signs with several encodings are written in one way`() {
        assertEquals("sign(-) sign(-) sign(-) sign(*) sign(*) sign(/) sign(/) sign(→) sign(→)", tokensOf("−–-×·÷∕→->"))
        assertEquals("word(µ)", tokensOf("\u00b5").replace("\u03bc", "µ"))
    }

    @Test
    fun `raised digits are exponents and small fractions are numbers`() {
        assertEquals("word(q) exponent(2)", tokensOf("q²"))
        assertEquals("word(q) exponent(-12)", tokensOf("q⁻¹²"))
        assertEquals("number(2) fraction(1/2)", tokensOf("2½"))
    }

    @Test
    fun `lowered digits and numbers after an underscore are indexes`() {
        assertEquals("word(log) index(12) sign(()", tokensOf("log₁₂("))
        assertEquals("word(log) index(1.5) number(3)", tokensOf("log_1.5 3"))
        assertEquals("word(log) sign(_) word(q)", tokensOf("log_q"))
        assertEquals(Span(3, 9), invalidNumberIn("log_1.2.3(5)"))
    }

    @Test
    fun `spans and spaces are those of the text`() {
        val tokens = tokenizer.tokenize("  12 wum\u00a0(3", TinyWorld.locale)

        assertEquals(listOf(Span(2, 4), Span(5, 8), Span(9, 10), Span(10, 11)), List(tokens.size) { tokens[it].span })
        assertEquals(listOf(true, true, true, false), List(tokens.size) { tokens[it].spaceBefore })
        assertEquals(Span(11, 11), tokens[tokens.size].span)
        assertEquals("12 wum (3", tokens.key(0, 4))
    }

    @Test
    fun `numbers have groups, decimals, exponents and other bases`() {
        assertEquals("number(1234567.5)", tokensOf("1,234,567.5"))
        assertEquals("number(1234567.5) number(1500)", tokensOf("1'234'567.5 1’500"))
        assertEquals("number(.5)", tokensOf(".5"))
        assertEquals("number(3e-4)", tokensOf("3e-4"))
        assertEquals("number(3) word(e)", tokensOf("3e"))
        assertEquals("number(0xff) number(0b101)", tokensOf("0xFF 0b101").lowercase())
    }

    @Test
    fun `a separator before something else does not belong to the number`() {
        assertEquals("number(5) sign(,) word(q)", tokensOf("5, q"))
        assertEquals("number(5.) word(q)", tokensOf("5. q"))
    }

    @Test
    fun `a dot directly after an abbreviation is a part of it`() {
        assertEquals("word(Bl) sign(.) number(500)", tokensOf("Bl.500"))
        assertEquals("word(bl) sign(.) number(1.5)", tokensOf("bl. 1.5"))
        assertEquals("word(bl) number(.5)", tokensOf("bl .5"))
        assertEquals("word(q) number(.5)", tokensOf("q.5"))
    }

    @Test
    fun `the locale chooses the separators`() {
        assertEquals("number(1234.5)", tokensOf("1.234,5", TinyWorld.commaLocale))
        assertEquals("number(1.5) sign(;) number(2)", tokensOf("1,5; 2", TinyWorld.commaLocale))
    }

    @Test
    fun `where commas separate decimals, other signs are clear too`() {
        val spaces = LocaleData("ZZ", decimalSeparator = ',', groupSeparator = '\u00a0', DateOrder.DayFirst)

        assertEquals("number(1234.5)", tokensOf("1 234,5", TinyWorld.commaLocale))
        assertEquals("number(1.5)", tokensOf("1.5", TinyWorld.commaLocale))
        assertEquals("number(1500)", tokensOf("1.500", TinyWorld.commaLocale))
        assertEquals("number(1234.5) number(1234567)", tokensOf("1.234,5 1.234.567", spaces))
        assertEquals("number(1.25)", tokensOf("1.25", spaces))
    }

    @Test
    fun `digits are grouped in pairs where the locale does so`() {
        val pairs = LocaleData("ZZ", '.', ',', DateOrder.DayFirst, hasPairs = true)

        assertEquals("number(1234567.5) number(100000)", tokensOf("12,34,567.5 100,000", pairs))
        assertEquals(Span(0, 8), invalidNumberIn("1,00,000"))
    }

    @Test
    fun `dates have dots, also with spaces`() {
        assertEquals("number(5) sign(.) number(1) sign(.) number(2027)", tokensOf("5. 1. 2027"))
        assertEquals("number(2027) sign(.) number(1) sign(.) number(5) sign(.)", tokensOf("2027. 1. 5."))
    }

    @Test
    fun `joiners belong to a word but make no difference`() {
        val joined = "q${Char(8205)}v${Char(8204)}"
        val key = foldedKey(phraseKey(joined))

        assertEquals("word($joined)", tokensOf(joined))
        assertEquals("qv", key)
    }

    @Test
    fun `commas between arguments do not group digits`() {
        assertEquals("word(biggest) sign(() number(1) sign(,) number(234) sign())", tokensOf("biggest(1,234)"))
        assertEquals("word(log) number(2) sign(() number(1) sign(,) number(234)", tokensOf("log2(1,234"))
        assertEquals("word(log) index(2) sign(() number(1) sign(,) number(234)", tokensOf("log_2(1,234"))
        assertEquals("word(root) number(2) sign(() number(1234)", tokensOf("root 2(1,234"))
        assertEquals("word(biggest) sign(() sign(() number(1234) sign())", tokensOf("biggest((1,234)"))
        assertEquals("word(wum) sign(() number(1234) sign())", tokensOf("wum(1,234)"))
    }

    @Test
    fun `commas separate the values of a list without parentheses too`() {
        assertEquals("word(biggest) number(3) sign(,) number(7) sign(,) number(5)", tokensOf("biggest 3,7,5"))
        assertEquals("word(biggest) sign(-) number(3) sign(,) number(7)", tokensOf("biggest -3,7"))
        assertEquals("word(biggest) number(50) sign(,) number(100) number(150)", tokensOf("biggest 50,100 150"))
        assertEquals(
            "sign(() word(biggest) number(5) sign(,) number(100) sign()) number(5100)",
            tokensOf("(biggest 5,100) 5,100"),
        )
    }

    @Test
    fun `a group that begins with zero shows that commas are in the numbers of a list`() {
        assertEquals("word(biggest) number(1000) number(2500)", tokensOf("biggest 1,000 2,500"))
        assertEquals("word(biggest) number(2500) number(1050)", tokensOf("biggest 2,500 1,050"))
    }

    @Test
    fun `a list ends at a parenthesis or at an operator, and only its own groups count`() {
        assertEquals("number(5) sign(,) number(100) sign()) sign(+) number(1000)", valuesIn("(biggest 5,100) + 1,000"))
        assertEquals("number(5) sign(,) number(100) sign(+) number(1000)", valuesIn("biggest 5,100 + 1,000"))
        assertEquals("number(5) sign(,) number(100) sign(-) number(1000)", valuesIn("biggest 5,100 -1,000"))
        assertEquals("number(5) sign(,) sign(-) number(100) sign(*) number(1234)", valuesIn("biggest 5,-100 * 1,234"))
        assertEquals("number(1) sign(/) number(2) sign(,) number(3)", valuesIn("biggest 1/2,3"))
        assertEquals("number(3) sign(,) number(7) word(pluso) number(1000)", valuesIn("biggest 3,7 pluso 1,000"))
    }

    @Test
    fun `the name of a function behind a number begins no list`() {
        assertEquals("number(5) word(biggest) number(1234)", tokensOf("5 biggest 1,234"))
        assertEquals("word(wum) number(1234)", tokensOf("wum 1,234"))
    }

    private fun valuesIn(text: String): String = tokensOf(text).substringAfter("word(biggest) ")

    @Test
    fun `digits that cannot be a number are found from the left`() {
        assertEquals(Span(0, 4), invalidNumberIn("1,23 + 1.2.3"))
        assertEquals(Span(2, 7), invalidNumberIn("+ 1.2.3"))
        assertEquals(Span(0, 5), invalidNumberIn("0b102"))
        assertEquals(Span(0, 2), invalidNumberIn("0x"))
        assertEquals(Span(0, 10), invalidNumberIn("1e99999999"))
        assertEquals(Span(1, 13), invalidNumberIn("q²²²²²²²²²²²²"))
    }

    @Test
    fun `signs of a question at the end are ignored`() {
        assertEquals("number(5)", tokensOf("5 = ?"))
        assertEquals("sign(=) number(5)", tokensOf("= 5"))
    }

    private fun invalidNumberIn(text: String): Span? {
        val error = tokenizer.tokenize(text, TinyWorld.locale).invalidNumber
        assertEquals(error?.let { ParseError(Reason.InvalidNumber, it.span) }, error)
        return error?.span
    }

    private fun tokensOf(text: String, locale: LocaleData = TinyWorld.locale): String {
        val tokens = tokenizer.tokenize(text, locale)
        return List(tokens.size) { index ->
            when (val token = tokens[index]) {
                is Token.Number -> "number(${token.digits})"
                is Token.Word -> "word(${token.text})"
                is Token.Symbol -> "sign(${token.text})"
                is Token.Subscript -> "index(${token.text})"
                is Token.Superscript -> "exponent(${token.exponent})"
                is Token.VulgarFraction -> "fraction(${token.numerator}/${token.denominator})"
                is Token.End -> "end"
            }
        }.joinToString(" ")
    }
}
