package net.akazakov.unitcast.parser.core.token

import net.akazakov.unitcast.parser.core.language.WordRole

/** The role of words that the parser leaves out, such as a sentence's object marker. */
public val silent: WordRole = WordRole("silent")

/** Which silent words the parser leaves out: more and more of them, until the query has a meaning. */
internal enum class SilentWords {
    /** Those that mean nothing else. */
    OnlySilent,

    /** Including those that could mean something else. */
    Ambiguous,

    /** Including those inside of a longer phrase with a meaning. */
    InPhrases,
}

/** The [tokens] without the silent words. */
internal fun withoutSilentWords(tokens: TokenList, words: QueryWords, which: SilentWords): TokenList {
    val kept = mutableListOf<Token>()
    var index = 0
    var isAfterSilent = false
    while (index < tokens.size) {
        val end = if (which == SilentWords.InPhrases) {
            words.roleAt(index, silent)?.end ?: (index + 1)
        } else {
            words.endAt(index, tokens)
        }
        val uses = words.phrases[index].find { it.end == end }?.uses.orEmpty()
        val isSilent = uses.any { it is WordUse.Role && it.role == silent }
        val hasMeaning = uses.any { it !is WordUse.Role || it.role != silent } ||
            words.meanings.unitsAt(index, end).isNotEmpty()
        if (isSilent && (which != SilentWords.OnlySilent || !hasMeaning)) {
            isAfterSilent = true
        } else {
            (index..<end).mapTo(kept) { if (isAfterSilent && it == index) tokens[it].withSpace() else tokens[it] }
            isAfterSilent = false
        }
        index = end
    }
    return if (kept.size == tokens.size) tokens else TokenList(kept + tokens[tokens.size], tokens.invalidNumber)
}

/** The end of the longest phrase or name of a place at [index]. */
private fun QueryWords.endAt(index: Int, tokens: TokenList): Int =
    maxOf(index + 1, zoneAt(index)?.end ?: 0, tokens.ends(index).firstOrNull { isKnown(index, it) } ?: 0)

/** The same token, but separated from the one before it. */
private fun Token.withSpace(): Token = when (this) {
    is Token.Word -> Token.Word(span, text, spaceBefore = true)
    is Token.Number -> Token.Number(span, text, spaceBefore = true, value, digits, isPlainInteger)
    is Token.Symbol -> Token.Symbol(span, text, spaceBefore = true)
    else -> this
}
