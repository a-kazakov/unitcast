package net.akazakov.unitcast.parser.core

import net.akazakov.unitcast.parser.core.catalog.UnitReading
import net.akazakov.unitcast.parser.core.tree.Node

/** The answer of [QueryParser.parse]. */
public sealed interface ParseResult {
    /** The query has the meaning [tree]. [ambiguousWords] are the words that could be read in another way. */
    public class Success(public val tree: Node, public val ambiguousWords: List<AmbiguousWord>) : ParseResult

    /** The query has no meaning. */
    public class Failure(public val error: ParseError) : ParseResult
}

/**
 * A word with several readings that all give the query a meaning.
 *
 * To switch to another of the [options], parse the text again with a [ReadingChoice] for this [span].
 */
public class AmbiguousWord(
    public val span: Span,
    /** The reading that the tree uses. */
    public val selected: UnitReading,
    /** Two or more readings in the order of their priority; [selected] is one of them. */
    public val options: List<UnitReading>,
)
