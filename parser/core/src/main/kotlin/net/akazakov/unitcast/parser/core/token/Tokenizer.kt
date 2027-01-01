package net.akazakov.unitcast.parser.core.token

import net.akazakov.unitcast.parser.core.LocaleData
import net.akazakov.unitcast.parser.core.ParseError
import net.akazakov.unitcast.parser.core.Reason
import net.akazakov.unitcast.parser.core.Span
import net.akazakov.unitcast.parser.core.language.FunctionName
import net.akazakov.unitcast.parser.core.language.NumberSyntax
import net.akazakov.unitcast.parser.core.rule.Operand
import net.akazakov.unitcast.parser.core.rule.ValueType
import net.akazakov.unitcast.parser.core.tree.NumberLiteral
import java.math.BigDecimal

/** Tokens of one query; the last one is [Token.End]. */
internal class TokenList(
    private val tokens: List<Token>,
    /** The leftmost number that cannot be read. */
    val invalidNumber: ParseError?,
) {
    /** Number of tokens without the end. */
    val size: Int get() = tokens.size - 1

    /** The token at [index], or the end for every index after the last token. */
    operator fun get(index: Int): Token = tokens[minOf(index, size)]

    fun isSymbol(index: Int, sign: String): Boolean = get(index).let { it is Token.Symbol && it.text == sign }

    /** The number at [index] if it belongs to the word before it. */
    fun indexAt(index: Int): Operand? = when (val token = get(index)) {
        is Token.Subscript -> Operand(NumberLiteral(token.value, token.text, token.span), ValueType.Number)

        is Token.Number if !token.spaceBefore ->
            Operand(NumberLiteral(token.value, token.digits.removeSuffix("."), token.span), ValueType.Number)

        else -> null
    }

    /** The text of the tokens as it is looked up: one space between separated tokens, numbers without a locale. */
    fun key(start: Int, end: Int): String {
        if (end - start !in 1..MAX_PHRASE_TOKENS || end > size) return newKey(start, end)
        val index = start * MAX_PHRASE_TOKENS + end - start - 1
        return keys[index] ?: newKey(start, end).also { keys[index] = it }
    }

    /** The keys of all phrases that were looked up. */
    private val keys = arrayOfNulls<String>(tokens.size * MAX_PHRASE_TOKENS)

    private fun newKey(start: Int, end: Int): String = (start..<end).joinToString("") { index ->
        val token = this[index]
        val text = if (token is Token.Number) token.digits else token.text
        if (index > start && token.spaceBefore) " $text" else text
    }

    /** From the first to the last of these tokens; at the end of the query, the last token of all. */
    fun span(start: Int, end: Int): Span {
        val first = get(minOf(start, maxOf(size - 1, 0)))
        val last = get(maxOf(minOf(end, size) - 1, 0))
        return if (first.span.start <= last.span.end) first.span.union(last.span) else last.span
    }
}

/**
 * Splits a text into tokens. It knows no word: [functionOf] tells it where commas separate arguments, and
 * [isAbbreviation] which words a dot belongs to, so that it does not begin the number after them.
 */
internal class Tokenizer(
    private val syntax: NumberSyntax,
    private val ignoredEndings: Set<String>,
    private val functionOf: (String) -> FunctionName?,
    private val isAbbreviation: (String) -> Boolean,
) {
    fun tokenize(text: String, locale: LocaleData): TokenList = plainText(text, locale).let { plain ->
        Run(plain, NumberScanner(plain, locale, syntax)).readAll()
    }

    private inner class Run(private val text: String, private val numbers: NumberScanner) {
        private val tokens = mutableListOf<Token>()

        /** For each open parenthesis, whether it follows the name of a function. */
        private val parentheses = ArrayDeque<Boolean>()
        private var invalidNumber: ParseError? = null
        private var position = 0

        fun readAll(): TokenList {
            var start = text.endOfRun(0) { it.isSpace() }
            while (start < text.length) {
                readToken(start, spaceBefore = start > position)
                position = tokens.last().span.end
                start = text.endOfRun(position) { it.isSpace() }
            }
            return finish()
        }

        private fun readToken(start: Int, spaceBefore: Boolean) {
            val code = text.codePointAt(start)
            val date = dateFormat.matchAt(text, start)
            when {
                date != null -> readDate(date.value, start, spaceBefore)

                numbers.startsAt(start) && !(text[start] == '.' && isAfterAbbreviation(start)) -> readNumber(
                    start,
                    spaceBefore,
                )

                code in SUPERSCRIPTS -> readSuperscript(start, spaceBefore)

                code in SUBSCRIPT_DIGITS -> readSubscript(start, spaceBefore)

                text[start] == SUBSCRIPT_MARK && numbers.startsAt(start + 1) -> readSubscript(start, spaceBefore)

                Character.isLetter(code) -> readWord(start, spaceBefore)

                else -> readSign(start, spaceBefore)
            }
        }

        private fun isAfterAbbreviation(dot: Int): Boolean =
            tokens.lastOrNull().let { it is Token.Word && it.span.end == dot && isAbbreviation(it.text) }

        private fun finish(): TokenList {
            while (tokens.lastOrNull().let { it is Token.Symbol && it.text in ignoredEndings }) {
                tokens.removeAt(tokens.lastIndex)
            }
            tokens += Token.End(Span(text.length, text.length))
            return TokenList(tokens, invalidNumber)
        }

        private fun readNumber(start: Int, spaceBefore: Boolean) {
            val number = numbers.scan(start, grouping = parentheses.lastOrNull() != true)
            val span = Span(start, number.end)
            if (number.value == null && invalidNumber == null) {
                invalidNumber = ParseError(Reason.InvalidNumber, span)
            }
            tokens +=
                Token.Number(
                    span = span,
                    text = text.substring(start, number.end),
                    spaceBefore = spaceBefore,
                    value = number.value ?: BigDecimal.ZERO,
                    digits = number.digits,
                    isPlainInteger = number.isPlainInteger,
                )
        }

        /** Numbers and the dots between them, which are no decimal separators in any language. */
        private fun readDate(date: String, start: Int, spaceBefore: Boolean) {
            var position = start
            for ((index, part) in date.split(DOT).withIndex()) {
                val digits = part.trimStart()
                if (index > 0) tokens += Token.Symbol(Span(position - 1, position), DOT, spaceBefore = false)
                // Nothing follows the last dot of two numbers.
                if (digits.isEmpty()) break
                position += part.length - digits.length
                val span = Span(position, position + digits.length)
                tokens += Token.Number(span, digits, index == 0 && spaceBefore, digits.toBigDecimal(), digits, true)
                position = span.end + 1
            }
        }

        private fun readWord(start: Int, spaceBefore: Boolean) {
            val end = text.endOfRun(start) { Character.isLetter(it) || it.isMark() }
            tokens += Token.Word(Span(start, end), normalized(text.substring(start, end)), spaceBefore)
        }

        /** Raised digits, possibly after a raised minus. */
        private fun readSuperscript(start: Int, spaceBefore: Boolean) {
            val end = text.endOfRun(start + 1) { it in SUPERSCRIPT_DIGITS }
            val span = Span(start, end)
            val digits = normalized(text.substring(start, end))
            val exponent = digits.toIntOrNull()
            if (exponent == null && invalidNumber == null) invalidNumber = ParseError(Reason.InvalidNumber, span)
            tokens += Token.Superscript(span, digits, spaceBefore, exponent ?: 1)
        }

        /** Lowered digits, or a number after an underscore, which is how a keyboard writes them. */
        private fun readSubscript(start: Int, spaceBefore: Boolean) {
            if (text[start] == SUBSCRIPT_MARK) {
                val number = numbers.scan(start + 1, grouping = false)
                val span = Span(start, number.end)
                if (number.value == null && invalidNumber == null) {
                    invalidNumber = ParseError(Reason.InvalidNumber, span)
                }
                tokens += Token.Subscript(span, number.digits, spaceBefore, number.value ?: BigDecimal.ZERO)
            } else {
                val end = text.endOfRun(start) { it in SUBSCRIPT_DIGITS }
                val digits = normalized(text.substring(start, end))
                tokens += Token.Subscript(Span(start, end), digits, spaceBefore, digits.toBigDecimal())
            }
        }

        private fun readSign(start: Int, spaceBefore: Boolean) {
            val pair = listOf(ASCII_ARROW, DOUBLE_ASTERISK).find { text.startsWith(it, start) }
            val span = Span(start, if (pair == null) text.nextCodePoint(start) else start + pair.length)
            val sign = when (val written = text.substring(span.start, span.end)) {
                COLON if spaceBefore && divisor.matchesAt(text, span.end) -> SLASH
                ASCII_ARROW -> ARROW
                DOUBLE_ASTERISK -> POWER
                else -> normalized(written)
            }
            tokens += fractionOrNull(sign, span, spaceBefore) ?: Token.Symbol(span, sign, spaceBefore)
            when (sign) {
                "(" -> parentheses.addLast(isAfterFunctionName())
                ")" -> parentheses.removeLastOrNull()
            }
        }

        /** The name of a function is one or two words, maybe with a number. The parenthesis is already in the list. */
        private fun isAfterFunctionName(): Boolean {
            val list = TokenList(tokens, invalidNumber = null)
            val end = tokens.lastIndex
            fun nameBefore(index: Int) = (1..MAX_NAME_TOKENS).firstNotNullOfOrNull {
                if (it > index) {
                    null
                } else {
                    functionOf(
                        list.key(index - it, index),
                    )
                }
            }
            return nameBefore(end) != null ||
                (end > 0 && list.indexAt(end - 1) != null && nameBefore(end - 1)?.isIndexed == true)
        }
    }

    private companion object {
        const val DOT = "."

        /** Day, month and year, or the other way round, or only a day and a month with a dot after each of them. */
        val dateFormat = Regex(
            """(?:\d{1,2}\. ?\d{1,2}\. ?\d{4}|\d{4}\. ?\d{1,2}\. ?\d{1,2})(?![\d.]*\d)""" +
                """|\d{1,2}\. ?\d{1,2}\.(?! ?[\d.])""",
        )

        /** What makes a colon with spaces around it a division, as it is written in much of Europe. */
        val divisor = Regex("""\s+[\d(]""")
        const val COLON = ":"
        const val SLASH = "/"
        const val ASCII_ARROW = "->"
        const val DOUBLE_ASTERISK = "**"
        const val POWER = "^"
        const val MAX_NAME_TOKENS = 2
        const val SUBSCRIPT_MARK = '_'
        const val SUBSCRIPT_DIGITS = "\u2080\u2081\u2082\u2083\u2084\u2085\u2086\u2087\u2088\u2089"
        const val SUPERSCRIPT_DIGITS = "\u2070\u00b9\u00b2\u00b3\u2074\u2075\u2076\u2077\u2078\u2079"
        const val SUPERSCRIPTS = "$SUPERSCRIPT_DIGITS⁻"

        operator fun String.contains(codePoint: Int): Boolean =
            indexOf(codePoint.toChar()) >= 0 && codePoint <= Char.MAX_VALUE.code

        fun Int.isSpace(): Boolean = Character.isWhitespace(this) || Character.isSpaceChar(this)

        val MARKS = setOf(
            CharCategory.NON_SPACING_MARK,
            CharCategory.COMBINING_SPACING_MARK,
            CharCategory.ENCLOSING_MARK,
        )

        fun Int.isMark(): Boolean = isJoiner(this) || CharCategory.valueOf(Character.getType(this)) in MARKS

        fun String.nextCodePoint(index: Int): Int = index + Character.charCount(codePointAt(index))

        inline fun String.endOfRun(start: Int, accepts: (Int) -> Boolean): Int {
            var end = start
            while (end < length && accepts(codePointAt(end))) end = nextCodePoint(end)
            return end
        }
    }
}

/** The sign of a conversion. */
public const val ARROW: String = "\u2192"

/** Reads a sign such as `½`, whose plain form is two numbers and a slash. */
private fun fractionOrNull(sign: String, span: Span, spaceBefore: Boolean): Token? {
    val parts = sign.split('/').map { it.toIntOrNull() }
    val numerator = parts.first()
    val denominator = parts.getOrNull(1)
    return if (parts.size != 2 || numerator == null || denominator == null) {
        null
    } else {
        Token.VulgarFraction(span, sign, spaceBefore, numerator, denominator)
    }
}
