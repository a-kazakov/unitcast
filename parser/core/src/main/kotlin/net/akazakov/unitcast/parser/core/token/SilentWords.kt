package net.akazakov.unitcast.parser.core.token

import net.akazakov.unitcast.parser.core.language.WordRole
import net.akazakov.unitcast.parser.core.tree.Convert
import net.akazakov.unitcast.parser.core.tree.Node

/** The role of words that the parser leaves out, such as a sentence's object marker. */
public val silent: WordRole = WordRole("silent")

/** The role of the words that ask for a number: between a value and a unit, they ask for the value in this unit. */
public val howMany: WordRole = WordRole("how-many")

/** The role of a word that ends a time where it stands. After a time with a beginning it is silent. */
public val untilAfter: WordRole = WordRole("until-after")

/** The role of the sign and the words for percent. */
public val percent: WordRole = WordRole("percent")

/** The role of a unit of duration in the form for a conversion to it, and not for an amount of it. */
public val inUnit: WordRole = WordRole("in-unit")

/** Which silent words the parser leaves out: more and more of them, until the query has a meaning. */
internal enum class SilentWords {
    /** Those that mean nothing else. */
    OnlySilent,

    /** Including those that ask for a number, and those for the end of a time. */
    Questions,

    /** Those that could mean something else, but not a word that asks for a number or ends a time. */
    ExceptQuestions,

    /** Including those that could mean something else. */
    Ambiguous,

    /** Including those inside of a longer phrase with a meaning. */
    InPhrases,
    ;

    /** The roles without a meaning. */
    val meaningless: Set<WordRole>
        get() = if (this == OnlySilent) setOf(silent) else setOf(silent, howMany, untilAfter)
}

/** What is left of a query without some of its silent words. */
internal class SpokenTokens(
    val tokens: TokenList,
    /** Whether a question about the number of a unit, or a word before the one for percent, is left out. */
    private val lacksQuestion: Boolean,
) {
    /**
     * Whether the [tree] can be the meaning of the query. A question about the number of a unit wants a conversion, and
     * without the word between them a number does not become a percentage.
     */
    fun isAnswer(tree: Node): Boolean = !lacksQuestion || tree is Convert
}

/** The [tokens] without the silent words. */
internal fun withoutSilentWords(tokens: TokenList, words: QueryWords, which: SilentWords): SpokenTokens {
    if (!words.hasRole(silent)) return SpokenTokens(tokens, lacksQuestion = false)
    val kept = mutableListOf<Token>()
    var index = 0
    var isAfterSilent = false
    var asksForUnit = false
    while (index < tokens.size) {
        val end = if (which == SilentWords.InPhrases) {
            words.roleAt(index, silent)?.end ?: (index + 1)
        } else {
            words.endAt(index, tokens)
        }
        val uses = words.phrasesAt(index).find { it.end == end }?.uses.orEmpty()
        val isUnit = words.meanings.unitsAt(index, end).isNotEmpty()
        if (which.leavesOut(uses, isUnit)) {
            isAfterSilent = true
            asksForUnit = asksForUnit || (uses.hasRole(howMany) && words.isUnitWithoutNumberAt(end, tokens)) ||
                words.isPercentWithoutNumberAt(end, tokens)
        } else {
            (index..<end).mapTo(kept) { if (isAfterSilent && it == index) tokens[it].withSpace() else tokens[it] }
            isAfterSilent = false
        }
        index = end
    }
    val spoken = if (kept.size == tokens.size) tokens else TokenList(kept + tokens[tokens.size], tokens.invalidNumber)
    return SpokenTokens(spoken, asksForUnit)
}

private fun List<WordUse>.hasRole(role: WordRole) = any { it is WordUse.Role && it.role == role }

/** Whether a unit begins at [index] that no number follows, so it is not an amount of it. */
private fun QueryWords.isUnitWithoutNumberAt(index: Int, tokens: TokenList): Boolean =
    tokens.ends(index).any { tokens[it] !is Token.Number && meanings.unitsAt(index, it).isNotEmpty() }

private fun QueryWords.isPercentWithoutNumberAt(index: Int, tokens: TokenList): Boolean =
    roleAt(index, percent)?.let { tokens[it.end] !is Token.Number } == true

private fun SilentWords.leavesOut(uses: List<WordUse>, isUnit: Boolean): Boolean {
    val roles = uses.filterIsInstance<WordUse.Role>().map { it.role }
    val hasMeaning = isUnit || roles.size < uses.size || !meaningless.containsAll(roles)
    return when {
        silent !in roles -> false
        this == SilentWords.ExceptQuestions && (howMany in roles || untilAfter in roles) -> false
        else -> this >= SilentWords.ExceptQuestions || !hasMeaning
    }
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
