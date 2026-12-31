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

    private fun wordError(): ParseError? = firstUnknown(known())?.let {
        if (lexicon.isBeginning(tokens.key(it, tokens.size))) {
            ParseError(Reason.Incomplete, tokens.span(it, tokens.size))
        } else {
            ParseError(Reason.UnknownWord, tokens[it].span)
        }
    }

    /** For each token whether it belongs to something with a meaning. */
    fun known(): BooleanArray {
        val known = BooleanArray(tokens.size) { tokens[it] !is Token.Word || suffixes.isSuffix(it) }
        for (start in known.indices) {
            tokens.ends(start).firstOrNull { words.isKnown(start, it) }?.let { known.fill(true, start, it) }
        }
        // Most queries name no place, and the names of places are many.
        if (firstUnknown(known) != null) {
            for (start in known.indices) words.zoneAt(start)?.let { known.fill(true, start, it.end) }
        }
        return known
    }

    private fun firstUnknown(known: BooleanArray): Int? = known.indices.firstOrNull { !known[it] }
}
