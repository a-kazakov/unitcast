package net.akazakov.unitcast.parser.core.token

import net.akazakov.unitcast.parser.core.ParseError
import net.akazakov.unitcast.parser.core.Reason

/** Looks for words and numbers without a meaning before the search starts. */
internal class LexicalCheck(
    private val lexicon: Lexicon,
    private val tokens: TokenList,
    private val words: QueryWords,
    private val suffixes: NumberSuffixes,
) {
    /** The leftmost word or number without a meaning. An unfinished last phrase only counts after them. */
    fun error(): ParseError? {
        val word = wordError()
        val number = tokens.invalidNumber
        return when {
            word == null && number == null && tokens.size == 0 -> ParseError(Reason.Incomplete, tokens[0].span)
            word == null || number == null -> word ?: number
            word.reason == Reason.UnknownWord && word.span.start < number.span.start -> word
            else -> number
        }
    }

    private fun wordError(): ParseError? {
        val known = BooleanArray(tokens.size)
        for (start in known.indices) {
            words.ends(start).firstOrNull { words.isKnown(start, it) }?.let { known.fill(true, start, it) }
        }
        val unknown = known.indices.firstOrNull {
            !known[it] && tokens[it] is Token.Word && suffixes.suffixAt(it) == null
        }
        return unknown?.let {
            if (lexicon.isBeginning(tokens.key(it, tokens.size))) {
                ParseError(Reason.Incomplete, tokens.span(it, tokens.size))
            } else {
                ParseError(Reason.UnknownWord, tokens[it].span)
            }
        }
    }
}
