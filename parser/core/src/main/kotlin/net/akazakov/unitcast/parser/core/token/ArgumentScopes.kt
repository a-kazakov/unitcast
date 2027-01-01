package net.akazakov.unitcast.parser.core.token

import net.akazakov.unitcast.parser.core.language.FunctionName

/**
 * Where the commas of a [text] separate the arguments of a function, so that they are not in its numbers. This is so in
 * the parentheses behind the name of a function, and behind the name of one that takes a list without them.
 */
internal class ArgumentScopes(
    private val text: String,
    /** What is read of the text so far. */
    private val tokens: List<Token>,
    private val functionOf: (String) -> FunctionName?,
) {
    /** For the whole query and each open parenthesis, the position up to which arguments stand there. */
    private val scopes = ArrayDeque(listOf(0))

    /** Goes into the parenthesis that is the last token. */
    fun open() {
        val list = TokenList(tokens, invalidNumber = null)
        val end = tokens.lastIndex
        val hasIndex = end > 0 && list.indexAt(end - 1) != null
        val isCall = nameBefore(end) != null || (hasIndex && nameBefore(end - 1)?.function?.isIndexed == true)
        scopes.addLast(if (isCall) text.length else 0)
    }

    fun close() {
        if (scopes.size > 1) scopes.removeLast()
    }

    /** Whether commas separate arguments at the number that starts at [start], the next token. */
    fun areSeparatedAt(start: Int): Boolean {
        if (start >= scopes.last() && startsList()) {
            val end = text.endOfList(start)
            if (!groupWithZero.containsMatchIn(text.substring(start, end))) scopes[scopes.lastIndex] = end
        }
        return start < scopes.last()
    }

    /** Whether the next token, maybe after its sign, is the first value of a list. A name after a number is a unit. */
    private fun startsList(): Boolean {
        val hasSign = tokens.lastOrNull().let { it is Token.Symbol && it.text == "-" }
        val name = nameBefore(if (hasSign) tokens.lastIndex else tokens.size)
        return name != null && name.function.function.signature.arity == null &&
            tokens.getOrNull(name.start - 1).let { it !is Token.Number && it !is Token.VulgarFraction }
    }

    private class Name(val start: Int, val function: FunctionName)

    /** The name of a function in front of the token [end]: the longest one. */
    private fun nameBefore(end: Int): Name? {
        val list = TokenList(tokens, invalidNumber = null)
        // A name ends with a word or is a sign.
        val most = if (tokens.getOrNull(end - 1) is Token.Word) MAX_PHRASE_TOKENS else 1
        return (minOf(most, end) downTo 1).firstNotNullOfOrNull { length ->
            functionOf(list.key(end - length, end))?.let { Name(end - length, it) }
        }
    }

    private companion object {
        /** Nobody begins a number with a zero, so that these commas are in numbers: `1,000`. */
        val groupWithZero = Regex("""\d,0\d\d(?!\d)""")
    }
}

/** Where a list whose first value is at [start] ends: at a parenthesis that closes around it or at an operator. */
private fun String.endOfList(start: Int): Int {
    var depth = 0
    var before = ' '
    for (index in start..<length) {
        val sign = this[index]
        if (sign == '(') depth++
        if (sign == ')') depth--
        if (depth < 0 || (depth == 0 && isOperatorAt(index, before))) return index
        if (!sign.isWhitespace()) before = sign
    }
    return length
}

/**
 * Whether an operator stands at [index], with the character [before] it. The sign of the next value is none, nor is the
 * slash in a fraction.
 */
private fun String.isOperatorAt(index: Int, before: Char): Boolean {
    val isSpaced = getOrNull(index + 1)?.isWhitespace() == true
    return when (this[index]) {
        '*', '×', '÷' -> true
        '/' -> isSpaced
        '+', '-', '−' -> before != ',' && before != ';' && (isSpaced || before.isDigit() || before == ')')
        else -> false
    }
}
