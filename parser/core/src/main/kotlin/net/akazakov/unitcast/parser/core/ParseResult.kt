package net.akazakov.unitcast.parser.core

import net.akazakov.unitcast.parser.core.catalog.Reading
import net.akazakov.unitcast.parser.core.tree.Node

/** The answer of [QueryParser.parse]. */
public sealed interface ParseResult {
    /** The query has the meaning [tree]. */
    public class Success(
        public val tree: Node,
        /** The words that could be read in another way. */
        public val ambiguousWords: List<AmbiguousWord>,
        /** The languages of the words that leave no doubt, and of the readings that the user has picked. */
        public val languages: Set<String> = emptySet(),
        private val read: (List<ReadingChoice>) -> Node? = { null },
    ) : ParseResult {
        /** What the query says with these [choices] and no others, or `null` if it then has no meaning. */
        public fun treeWith(choices: List<ReadingChoice>): Node? = read(choices)
    }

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
    public val selected: Reading,
    /** Two or more readings in the order of their priority; [selected] is one of them. */
    public val options: List<Reading>,
)
