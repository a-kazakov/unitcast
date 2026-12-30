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

/** Stands in a phrase where it is glued to another word: `_x` is an ending, `x_` a beginning. */
internal const val GLUE = "_"

/**
 * Splits unknown words into known ones: a text in a script without spaces anywhere, a number in one word into the
 * words for its parts, and every other word only into one word with the beginnings and the endings that the language
 * pack marks.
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
                piecesOf(token, hasPrevious = index > 0, next = tokens[index + 1])
            }
            pieces ?: listOf(token)
        }
        return TokenList(all + tokens[tokens.size], tokens.invalidNumber)
    }

    private fun piecesOf(word: Token.Word, hasPrevious: Boolean, next: Token): List<Token>? {
        // The text of a word with other characters than the query has no positions there.
        if (word.text.length != word.span.end - word.span.start) return null
        val lengths = if (word.text.any { it.isDense() }) {
            shortestSplit(word.text, { isCut(word.text, it) }) { piece, other ->
                lexicon.isWord(piece, if (other == null) next is Token.Number else lexicon.isNumber(other))
            }
        } else {
            shortestSplit(word.text, { true }) { piece, _ -> lexicon.isNumber(piece) }
        }
        return if (lengths != null) {
            tokensOf(word, lengths.map { word.text.substring(it.start, it.end) to it })
        } else {
            val isPrefix = next is Token.Number && !next.spaceBefore && lexicon.isPhrase(word.text + GLUE)
            val pieces = if (isPrefix) {
                listOf(word.text + GLUE to Span(0, word.text.length))
            } else {
                gluedPieces(word.text, isGlued = hasPrevious && !word.spaceBefore)
            }
            pieces?.let { tokensOf(word, it) }
        }
    }

    private fun tokensOf(word: Token.Word, pieces: List<Pair<String, Span>>): List<Token> =
        pieces.mapIndexed { index, (text, span) ->
            val place = Span(word.span.start + span.start, word.span.start + span.end)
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
    private fun gluedPieces(text: String, isGlued: Boolean): List<Pair<String, Span>>? =
        if (isGlued && lexicon.isPhrase(GLUE + text)) {
            listOf(GLUE + text to Span(0, text.length))
        } else {
            coreOf(text)?.let { core ->
                val start = Span(0, core.start) to text.substring(0, core.start) + GLUE
                val end = Span(core.end, text.length) to GLUE + text.substring(core.end)
                val pieces = listOf(start, core to text.substring(core.start, core.end), end)
                pieces.filter { (span, _) -> span.start < span.end }.map { (span, piece) -> piece to span }
            }
        }

    /** The longest known word in the [text] with only a marked beginning and a marked ending around it. */
    private fun coreOf(text: String): Span? {
        val beginnings = 1..<minOf(text.length, MAX_PIECE)
        val endings = text.length - 1 downTo maxOf(1, text.length - MAX_PIECE)
        val starts = listOf(0) + beginnings.filter { lexicon.isPhrase(text.substring(0, it) + GLUE) }
        val ends = listOf(text.length) + endings.filter { lexicon.isPhrase(GLUE + text.substring(it)) }
        return starts.flatMap { start -> ends.filter { it > start }.map { Span(start, it) } }.drop(1)
            .sortedByDescending { it.end - it.start }
            .find { lexicon.isWord(text.substring(it.start, it.end), isBeforeNumber = true) }
    }

    private fun Char.isDense(): Boolean = this >= FIRST_DENSE && UnicodeScript.of(code) in dense

    private fun Char.isMark(): Boolean = category == CharCategory.NON_SPACING_MARK ||
        category == CharCategory.COMBINING_SPACING_MARK

    private companion object {
        const val MAX_PIECE = 16
        const val FIRST_DENSE = '\u0e00'
    }
}
