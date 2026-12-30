package net.akazakov.unitcast.parser.core.token

import net.akazakov.unitcast.parser.core.language.NumberSuffix

/** Finds letters that multiply the number before them. */
internal class NumberSuffixes(
    private val suffixes: List<NumberSuffix>,
    private val tokens: TokenList,
    private val words: QueryWords,
) {
    /** The suffix that the token at [index] is to the number before it. */
    fun suffixAt(index: Int): NumberSuffix? {
        val token = tokens[index]
        val isAttached = index > 0 && token is Token.Word && !token.spaceBefore && tokens[index - 1] is Token.Number
        return suffixes
            .takeIf { isAttached }
            ?.firstOrNull { it.text == token.text && (!it.needsUnitBefore || isUnitBefore(index - 1)) }
    }

    /** Whether the tokens before [index] are a unit that is written before its number. */
    private fun isUnitBefore(index: Int): Boolean = (maxOf(index - MAX_PHRASE_TOKENS, 0)..<index).any { start ->
        words.unitsAt(start, index).any { it.writtenBefore }
    }
}
