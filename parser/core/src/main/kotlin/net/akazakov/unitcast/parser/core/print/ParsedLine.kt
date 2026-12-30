package net.akazakov.unitcast.parser.core.print

import net.akazakov.unitcast.parser.core.Span

/** A tree written as a formula. */
public class ParsedLine(
    public val text: String,
    /** The numbers, units, dates and names of the formula, from left to right. */
    public val segments: List<Segment>,
)

/** A piece of a [ParsedLine] and the part of the query that it comes from. */
public data class Segment(val printed: Span, val source: Span)
