package net.akazakov.unitcast.parser.core.search

/** Bounds that keep the search fast and its answer printable, whatever the query is. */
internal object Limits {
    const val CHARACTERS: Int = 20_000
    const val TOKENS: Int = 1000

    /** Good candidates of different types for one part of the text; the cheapest are kept. */
    const val CANDIDATES: Int = 12

    /** Units that one quotient or product of units consists of. */
    const val UNIT_FACTORS: Int = 16

    /** Combinations of candidates in the whole search. */
    const val STEPS: Int = 20_000

    /** Constructs inside each other, such as signs. A pair of parentheses counts twice: for itself and its content. */
    const val DEPTH: Int = 64

    /** Nodes of a tree. A percent change writes its base twice, so a short chain can grow large. */
    const val WEIGHT: Int = 4096

    /** Nodes above each other in a tree, so that a recursive function can visit it on a small stack. */
    const val HEIGHT: Int = 512
}

/** Stops a search that goes beyond [Limits]. */
internal class TooComplexException : RuntimeException("the query is too complex")

/** Counts the work of one search. */
internal class Budget {
    var steps: Int = 0
        private set
    private var depth = 0

    fun step() {
        steps++
        check(steps <= Limits.STEPS)
    }

    fun <T> nested(block: () -> T): T {
        depth++
        check(depth <= Limits.DEPTH)
        return block().also { depth-- }
    }

    fun check(isWithinLimit: Boolean) {
        if (!isWithinLimit) throw TooComplexException()
    }
}
