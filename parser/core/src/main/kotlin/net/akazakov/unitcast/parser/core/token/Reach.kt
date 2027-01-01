package net.akazakov.unitcast.parser.core.token

import java.util.BitSet

/**
 * Notes which words a part of the search has asked for a meaning that the user can change, by the index of their first
 * token. As long as all of these words keep their meaning, this part has the same result.
 */
internal class Reach {
    private var words = BitSet()

    fun add(start: Int) {
        words.set(start)
    }

    /** A [value] and the [words] that it depends on. */
    class Result<V>(val value: V, private val words: BitSet) {
        fun dependsOn(others: IntRange): Boolean = words.nextSetBit(others.first) in others

        /** Something that only depends on the value. */
        fun <T> map(change: (V) -> T): Result<T> = Result(change(value), words)

        fun addTo(reach: Reach) {
            reach.words.or(words)
        }
    }

    /**
     * The result of the [work] with the words that it has asked for. They also count for the work around it. It is
     * inline, because the search is deep and the stack of a background thread is small.
     */
    inline fun <V> of(work: () -> V): Result<V> {
        val outer = words
        words = BitSet()
        val result = Result(work(), words)
        words = outer
        result.addTo(this)
        return result
    }
}

/**
 * A word with a different meaning than in an earlier search.
 *
 * @property start the index of its first token.
 * @property names where the names of units begin that could contain the word.
 */
internal class Change(val start: Int, val names: IntRange)

/**
 * The results of one kind of work by the index of the token where it starts.
 *
 * One after an [earlier] one for the same query takes over everything that does not depend on the [changes] between
 * them. So a query with many ambiguous words is not read from the beginning for each of them.
 */
internal class Memo<V>(
    private val reach: Reach,
    private val earlier: Memo<V>? = null,
    private val changes: List<Change> = emptyList(),
) {
    private val known = HashMap<Int, Reach.Result<V>>()

    inline fun getOrPut(start: Int, work: () -> V): V {
        val result = find(start)?.also { it.addTo(reach) } ?: reach.of(work).also { known[start] = it }
        return result.value
    }

    private fun find(start: Int): Reach.Result<V>? =
        known[start] ?: earlier?.known?.get(start)?.takeIf { old -> changes.none { old.dependsOn(it.names) } }
}
