package net.akazakov.unitcast.parser.core.token

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

/** A later search only repeats the work that has asked for a word with another meaning. */
class MemoTest {
    private val done = mutableListOf<Int>()

    /** At each start the work asks for three words from there on, and for what the next start has found. */
    private class Search(val done: MutableList<Int>, earlier: Search? = null, changes: List<Change> = emptyList()) {
        val reach = Reach()
        val memo: Memo<Int> = Memo(reach, earlier?.memo, changes)

        fun at(start: Int): Int = memo.getOrPut(start) {
            done += start
            reach.add(start)
            if (start % CHAIN == CHAIN - 1) start else at(start + 1)
        }
    }

    private fun repeatedAfter(vararg changes: Change): List<Int> {
        val first = Search(mutableListOf())
        (0..<WORDS).forEach(first::at)
        val later = Search(done, first, changes.toList())
        assertEquals((0..<WORDS).map(first::at), (0..<WORDS).map(later::at))
        return done.sorted()
    }

    @Test
    fun `nothing is done twice`() {
        assertEquals(emptyList<Int>(), repeatedAfter())
    }

    @Test
    fun `whatever asked for the word is repeated, even through other results`() {
        assertEquals(listOf(4, 5, 6), repeatedAfter(Change(6, 6..6)))
    }

    @Test
    fun `each change counts`() {
        assertEquals(listOf(0, 8, 9, 10, 11), repeatedAfter(Change(0, 0..0), Change(11, 11..11)))
    }

    @Test
    fun `a name that may contain the word counts as well`() {
        assertEquals(listOf(0, 1, 2, 3, 4, 5), repeatedAfter(Change(5, 3..5)))
    }

    private companion object {
        const val WORDS = 12
        const val CHAIN = 4
    }
}
