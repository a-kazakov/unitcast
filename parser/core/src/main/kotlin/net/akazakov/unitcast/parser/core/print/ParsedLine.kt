package net.akazakov.unitcast.parser.core.print

import net.akazakov.unitcast.parser.core.Span

/** A tree written as a formula. */
public class ParsedLine(
    public val text: String,
    /** The numbers, units, dates and names of the formula, from left to right. */
    public val segments: List<Segment>,
) {
    /** The smallest segment that comes from the [word] of the query, or from more than it. */
    public fun segmentOf(word: Span): Segment? = segments
        .filter { it.source.start <= word.start && word.end <= it.source.end && it.printed.start < it.printed.end }
        .minByOrNull { it.source.end - it.source.start }

    /**
     * The same formula with [name] to the [power] in the query, without its sign, instead of what it shows for the
     * [word] of the query.
     */
    public fun renamed(word: Span, name: String, power: Int = 1): ParsedLine {
        val own = segments.filter { it.source == word }.map { it.printed }
        val start = if (own.isEmpty()) return this else own.first().start
        // The formula may have a power of a unit for the word, which is not a segment.
        val exponent = exponent.matchAt(text, own.last().end)?.value.orEmpty()
        val old = Span(start, own.last().end + exponent.length)
        val sign = if (exponent.startsWith("^-")) "-" else ""
        val written = if (power == 1 && sign.isEmpty()) name else "$name^$sign$power"
        val shift = written.length - (old.end - old.start)
        val segments = segments.filter { it.printed.end <= old.start } +
            Segment(Span(start, start + name.length), word) +
            segments.filter { it.printed.start >= old.end }
                .map { it.copy(printed = Span(it.printed.start + shift, it.printed.end + shift)) }
        return ParsedLine(text.replaceRange(old.start, old.end, written), segments)
    }

    /**
     * Where the formula shows the [word] of the query: its segment, or else the sign between the two segments that come
     * from the text on both sides of it, or the nearest segment. `null` if the formula has no segments.
     */
    public fun placeOf(word: Span): Span? {
        val before = segments.filter { it.source.end <= word.start }.maxByOrNull { it.source.end }?.printed
        val after = segments.filter { it.source.start >= word.end }.minByOrNull { it.source.start }?.printed
        val sign = listOfNotNull(before, after).sortedBy { it.start }.takeIf { it.size == 2 }
            ?.let { (left, right) -> (left.end..<right.start).findLast { isSign(text[it]) } }
        return segmentOf(word)?.printed ?: sign?.let { Span(it, it + 1) } ?: before ?: after
    }

    private fun isSign(char: Char) = !char.isLetterOrDigit() && !char.isWhitespace() && char !in "()"

    private companion object {
        val exponent = Regex("""\^-?\d+""")
    }
}

/** A piece of a [ParsedLine] and the part of the query that it comes from. */
public data class Segment(val printed: Span, val source: Span)
