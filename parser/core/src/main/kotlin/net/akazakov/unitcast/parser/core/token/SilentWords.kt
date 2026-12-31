package net.akazakov.unitcast.parser.core.token

import net.akazakov.unitcast.parser.core.language.WordRole

/** The role of words that the parser leaves out, such as a sentence's object marker. */
public val silent: WordRole = WordRole("silent")

/** The role of the words that ask for a number. They mean something only at the beginning of some queries. */
public val howMany: WordRole = WordRole("how-many")

/** The role of a word that ends a time where it stands. After a time with a beginning it is silent. */
public val untilAfter: WordRole = WordRole("until-after")

/** Which silent words the parser leaves out: more and more of them, until the query has a meaning. */
internal enum class SilentWords {
    /** Those that mean nothing else. */
    OnlySilent,

    /** Including those that ask for a number, and those for the end of a time. */
    Questions,

    /** Including those that could mean something else. */
    Ambiguous,

    /** Including those inside of a longer phrase with a meaning. */
    InPhrases,
    ;

    /** The roles without a meaning. A question is only recognized where it [isFirst]. */
    fun meaningless(isFirst: Boolean): Set<WordRole> = when {
        this != OnlySilent -> setOf(silent, howMany, untilAfter)
        isFirst -> setOf(silent)
        else -> setOf(silent, howMany)
    }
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
        val hasMeaning = words.meanings.unitsAt(index, end).isNotEmpty() ||
            uses.any { it !is WordUse.Role || it.role !in which.meaningless(isFirst = kept.isEmpty()) }
        if (isSilent && (which >= SilentWords.Ambiguous || !hasMeaning)) {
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
