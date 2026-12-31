package net.akazakov.unitcast.parser.core.search

import net.akazakov.unitcast.parser.core.AmbiguousWord
import net.akazakov.unitcast.parser.core.Span
import net.akazakov.unitcast.parser.core.catalog.UnitReading
import java.util.BitSet

/** Numbers the readings of the words of one query, so that [Evidence] can hold them in bit sets. */
internal class ReadingIndex {
    private val readings = LinkedHashMap<Pair<Span, UnitReading>, WordReading>()

    private class WordReading(val number: Int, val span: Span, val rank: Int, val reading: UnitReading)

    /** The number of the [reading] with this [rank] of the word at [span]. */
    fun numberOf(span: Span, rank: Int, reading: UnitReading): Int =
        readings.getOrPut(span to reading) { WordReading(readings.size, span, rank, reading) }.number

    /** The readings of [alive] that belong to one of the words at [spans]. */
    fun at(spans: Set<Span>, alive: BitSet): BitSet =
        BitSet().apply { readings.values.filter { it.span in spans && alive[it.number] }.forEach { set(it.number) } }

    /** The [used] readings of the word at [span]. */
    fun unitsAt(span: Span, used: BitSet): List<UnitReading> =
        readings.values.filter { it.span == span && used[it.number] }.map { it.reading }

    /** The words with one [chosen] and several [alive] readings, in the order of the text. */
    fun ambiguousWords(chosen: BitSet, alive: BitSet): List<AmbiguousWord> {
        val options = readings.values.filter { alive[it.number] }.groupBy { it.span }
        return readings.values
            .filter { chosen[it.number] && options[it.span].orEmpty().size > 1 }
            .sortedBy { it.span.start }
            .map { selected ->
                val sorted = options.getValue(selected.span).sortedBy { it.rank }
                AmbiguousWord(selected.span, selected.reading, sorted.map { it.reading })
            }
    }
}
