package net.akazakov.unitcast.parser.core.token

import net.akazakov.unitcast.parser.core.language.NumberSuffix

/** Finds letters that multiply the number before them. */
internal class NumberSuffixes(
    private val suffixes: List<NumberSuffix>,
    private val tokens: TokenList,
    private val words: QueryWords,
) {
    /** The suffix that the token at [index] can be, if there is a unit on either side. */
    fun suffixAt(index: Int): NumberSuffix? {
        val token = tokens[index].takeIf { index > 0 && it is Token.Word && tokens[index - 1] is Token.Number }
        return token?.let { word -> suffixes.firstOrNull { it.text.equals(word.text, ignoreCase = true) } }
    }

    /** The suffix at [index] if it needs no unit. */
    fun suffixAloneAt(index: Int): NumberSuffix? = suffixAt(index)?.takeIf {
        it.standsAlone && it.text == tokens[index].text
    }

    /** Whether the token at [index] multiplies the number before it, or could do so. */
    fun isSuffix(index: Int): Boolean = suffixAt(index) != null &&
        (suffixAloneAt(index) != null || isUnitBefore(index - 1) || isUnitAfter(index))

    /** Whether the tokens before [index] are a unit that is written before its number. */
    private fun isUnitBefore(index: Int): Boolean = (maxOf(index - MAX_PHRASE_TOKENS, 0)..<index).any { start ->
        words.unitsAt(start, index).any { it.writtenBefore }
    }

    /** Whether a unit follows the suffix at [index]. A word that also has a role in the grammar is not enough. */
    private fun isUnitAfter(index: Int): Boolean {
        val start = index + 1
        return start < tokens.size && words.find<WordUse.Role, WordUse.Role>(start) { it } == null &&
            words.ends(start).any { end -> words.unitsAt(start, end).any { it.writtenAfter } }
    }
}
