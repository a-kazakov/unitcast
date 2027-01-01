package net.akazakov.unitcast.parser.core.token

import net.akazakov.unitcast.parser.core.Span
import java.lang.Character.UnicodeScript

/** Scripts in which words follow each other without a space. */
private val dense = setOf(
    UnicodeScript.HAN,
    UnicodeScript.HIRAGANA,
    UnicodeScript.KATAKANA,
    UnicodeScript.THAI,
    UnicodeScript.LAO,
    UnicodeScript.KHMER,
    UnicodeScript.MYANMAR,
)

private fun Lexicon.isNumber(key: String) = isUsed(key) { it is WordUse.Number }

/** Stands in a phrase where it is glued to another word: `_x` is an ending, `x_` a beginning. */
internal const val GLUE = "_"

/**
 * Splits unknown words into known ones: a text in a script without spaces anywhere, a number in one word into the
 * words for its parts, signs of constants, and every other word only into one word with the beginnings and the endings
 * that the language pack marks.
 */
internal class WordSplitter(private val lexicon: Lexicon) {
    /** The [tokens] with the pieces of the words that are not [known]. */
    fun split(tokens: TokenList, known: BooleanArray): TokenList {
        if (known.all { it }) return tokens
        val all = (0..<tokens.size).flatMap { index ->
            val token = tokens[index]
            val pieces = if (known[index] || token !is Token.Word) {
                null
            } else {
                piecesOf(token, hasPrevious = index > 0, (index + 1..index + MAX_FOLLOWING).map(tokens::get))
            }
            pieces ?: listOf(token)
        }
        return TokenList(all + tokens[tokens.size], tokens.invalidNumber)
    }

    /** The pieces of the [word] with the tokens [after] it. */
    private fun piecesOf(word: Token.Word, hasPrevious: Boolean, after: List<Token>): List<Token>? {
        val next = after.first()
        val lengths = if (word.text.any { it.isDense() }) {
            shortestSplit(word.text, { isCut(word.text, it) }) { piece, other ->
                lexicon.isWord(piece, if (other == null) next is Token.Number else lexicon.isNumber(other))
            }
        } else {
            shortestSplit(word.text, { true }) { piece, _ -> lexicon.isNumber(piece) } ?: signsIn(word.text)
        }
        return if (lengths != null) {
            tokensOf(word, lengths.map { word.text.substring(it.start, it.end) to it })
        } else {
            val isPrefix = next is Token.Number && !next.spaceBefore && lexicon.isPhrase(word.text + GLUE)
            val pieces = if (isPrefix) {
                listOf(word.text + GLUE to Span(0, word.text.length))
            } else {
                val following = after.takeWhile { it is Token.Word || it.text == APOSTROPHE }
                    .map { if (it.spaceBefore) " " + it.text else it.text }
                gluedPieces(word.text, isGlued = hasPrevious && !word.spaceBefore, following)
            }
            pieces?.let { tokensOf(word, it) }
        }
    }

    /** Constants without a space, as in `2πe`, if one of them is a sign. In Latin letters it would be another word. */
    private fun signsIn(text: String): List<Span>? {
        val areConstants = text.all { char -> lexicon.isUsed("$char") { it is WordUse.Mathematical } }
        return text.indices.map { Span(it, it + 1) }.takeIf { areConstants && text.any { it > LAST_LATIN } }
    }

    private fun tokensOf(word: Token.Word, pieces: List<Pair<String, Span>>): List<Token> =
        pieces.mapIndexed { index, (text, span) ->
            // A character of the query can be two of the text; then the positions are not exact.
            val start = minOf(word.span.start + span.start, word.span.end - 1)
            val place = Span(start, (word.span.start + span.end).coerceIn(start + 1, word.span.end))
            Token.Word(place, text, spaceBefore = index == 0 && word.spaceBefore)
        }

    /**
     * The fewest words that make up the [text]; of several ways the one with the longest first word. [isWord] gets a
     * piece and the one after it.
     */
    private fun shortestSplit(
        text: String,
        isStart: (Int) -> Boolean,
        isWord: (String, String?) -> Boolean,
    ): List<Span>? {
        val best = arrayOfNulls<List<Span>>(text.length + 1)
        best[text.length] = emptyList()
        for (start in text.indices.reversed().filter(isStart)) {
            for (end in minOf(text.length, start + MAX_PIECE) downTo start + 1) {
                val rest = best[end]
                val isShorter = rest != null && rest.size + 1 < (best[start]?.size ?: Int.MAX_VALUE)
                val next = rest?.firstOrNull()?.let { text.substring(it.start, it.end) }
                if (isShorter && isWord(text.substring(start, end), next)) best[start] = listOf(Span(start, end)) + rest
            }
        }
        return best[0]
    }

    /** Whether a word can end before the character at [index]. */
    private fun isCut(text: String, index: Int): Boolean = index == 0 ||
        (!text[index].isMark() && (text[index].isDense() || text[index - 1].isDense()))

    /** Beginnings, one word, and endings. Directly after a number or a sign there may be nothing but an ending. */
    private fun gluedPieces(text: String, isGlued: Boolean, following: List<String>): List<Pair<String, Span>>? =
        if (isGlued && lexicon.isPhrase(GLUE + text)) {
            listOf(GLUE + text to Span(0, text.length))
        } else {
            (coreOf(text) ?: placeIn(text, following))?.let { core ->
                val start = Span(0, core.start) to text.substring(0, core.start) + GLUE
                val end = Span(core.end, text.length) to GLUE + text.substring(core.end)
                val pieces = listOf(start, core to text.substring(core.start, core.end), end)
                pieces.filter { (span, _) -> span.start < span.end }.map { (span, piece) -> piece to span }
            }
        }

    /** The first word of a place with two or three, after a marked beginning. */
    private fun placeIn(text: String, following: List<String>): Span? = (1..<minOf(text.length, MAX_PIECE))
        .filter { lexicon.isPhrase(text.substring(0, it) + GLUE) }
        .find { start ->
            following.indices.any { last ->
                val name = text.substring(start) + following.take(last + 1).joinToString("")
                lexicon.zonesOf(phraseKey(name)).isNotEmpty()
            }
        }?.let { Span(it, text.length) }

    /**
     * The longest known word in the [text] with only a marked beginning and a marked ending around it. One that only
     * occurs in a longer phrase goes last.
     */
    private fun coreOf(text: String): Span? {
        val beginnings = 1..<minOf(text.length, MAX_PIECE)
        val endings = text.length - 1 downTo maxOf(1, text.length - MAX_PIECE)
        val starts = listOf(0) + beginnings.filter { lexicon.isPhrase(text.substring(0, it) + GLUE) }
        val ends = listOf(text.length) + endings.filter { lexicon.isPhrase(GLUE + text.substring(it)) }
        val spans = starts.flatMap { start -> ends.filter { it > start }.map { Span(start, it) } }.drop(1)
            .sortedByDescending { it.end - it.start }
        return listOf(true, false).firstNotNullOfOrNull { isAlone ->
            spans.find { lexicon.isWord(text.substring(it.start, it.end), isBeforeNumber = true, isAlone) }
        }
    }

    private fun Char.isDense(): Boolean = this >= FIRST_DENSE && UnicodeScript.of(code) in dense

    private fun Char.isMark(): Boolean = category == CharCategory.NON_SPACING_MARK ||
        category == CharCategory.COMBINING_SPACING_MARK

    private companion object {
        const val MAX_PIECE = 16

        /** A name of a place can have two more words and an apostrophe after the first one. */
        const val MAX_FOLLOWING = 4
        const val APOSTROPHE = "'"
        const val FIRST_DENSE = '\u0e00'
        const val LAST_LATIN = '\u024f'
    }
}
