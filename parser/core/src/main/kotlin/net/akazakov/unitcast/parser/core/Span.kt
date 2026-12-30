package net.akazakov.unitcast.parser.core

/** A range of characters in the text of a query: from [start] up to, but not including, [end]. */
public data class Span(val start: Int, val end: Int) {
    init {
        require(start in 0..end) { "not a range: $start until $end" }
    }

    /** The smallest span that covers this one and [other]. */
    public fun union(other: Span): Span = Span(minOf(start, other.start), maxOf(end, other.end))
}
