package net.akazakov.unitcast.parser.core.search

import net.akazakov.unitcast.parser.core.rule.Operand
import net.akazakov.unitcast.parser.core.token.Change
import net.akazakov.unitcast.parser.core.token.Reach

/**
 * How the values of one level were joined from one start: the [first] ones, which are of a tighter level, and the
 * [steps] that make them longer.
 *
 * A step only depends on the values that end at one token and on the words after it. So a later search with another
 * meaning for some words only repeats the steps at these words, and those after them as long as the values differ.
 */
internal class Chain(val first: List<Candidate>, val steps: List<Step>) {
    /** All [values] up to one [end], and what follows them. */
    class Step(val end: Int, val values: List<Candidate>, val longer: Reach.Result<List<Candidate>>) {
        /** The last token that one of the longer values reaches. */
        val lastEnd: Int = longer.value.maxOfOrNull { it.end } ?: -1

        fun dependsOn(changes: List<Change>): Boolean = changes.any { longer.dependsOn(it.names) }

        fun withoutFailures(): Step = Step(end, values.withoutFailures(), longer.map { it.withoutFailures() })
    }

    /** All values of the chain, those that end first come first. */
    val values: List<Candidate> get() = steps.flatMap { it.values }

    /** The same without failures, for a search that only asks for a meaning: a failure never becomes one. */
    val withoutFailures: Chain by lazy(LazyThreadSafetyMode.NONE) {
        Chain(first.withoutFailures(), steps.map { it.withoutFailures() }.filter { it.values.isNotEmpty() })
    }
}

/**
 * Joins the [first] values with [longerOf], which gets all that end at one token, the cheapest one first. The [table]
 * is empty. This is inline because the search is deep, as [Reach.of] is.
 */
internal inline fun Reach.chainOf(
    first: List<Candidate>,
    table: CandidateTable<Operand>,
    longerOf: (List<Candidate>) -> List<Candidate>,
): Chain {
    val steps = mutableListOf<Chain.Step>()
    first.forEach(table::add)
    table.forEachEnd { end, values ->
        val longer = of { longerOf(values.sortedBy { it.evidence.cost }) }
        longer.value.forEach(table::add)
        steps += Chain.Step(end, values, longer)
    }
    return Chain(first, steps)
}

/** The same as [chainOf] with everything from an [earlier] chain that the changes between the two leave as it is. */
internal inline fun Reach.chainOf(
    first: List<Candidate>,
    earlier: EarlierChain,
    longerOf: (List<Candidate>) -> List<Candidate>,
): Chain {
    earlier.table.forEachEnd { end, values ->
        if (earlier.isSameFrom(end)) return Chain(first, earlier.joined())
        if (!earlier.repeats(end, values)) {
            earlier.add(Chain.Step(end, values, of { longerOf(values.sortedBy { it.evidence.cost }) }))
        }
    }
    return Chain(first, earlier.steps)
}

/** An earlier [chain] while a later one, which has other [first] values or other words, follows it. */
internal class EarlierChain(
    first: List<Candidate>,
    chain: Chain,
    private val changes: List<Change>,
    val table: CandidateTable<Operand>,
) {
    private val old = chain.steps
    private val lastChanged = old.indexOfLast { it.dependsOn(changes) }

    /** The first values that are not in the [table] yet. Most never are, because the later chain joins this one. */
    private val rest = ArrayDeque<Candidate>()

    /** The index of the next step of the earlier chain. */
    private var next: Int

    /** Up to this token the values may differ from the earlier ones. */
    private var different: Int

    /** The steps of the later chain. */
    val steps: MutableList<Chain.Step> = mutableListOf()

    init {
        val other = differentEnds(first, chain.first)
        different = other?.last ?: -1
        next = old.indexOfFirst { it.dependsOn(changes) || (other != null && it.end >= other.first) }
            .let { if (it < 0) old.size else it }
        steps += old.subList(0, next)
        val start = minOf(old.getOrNull(next)?.end ?: Int.MAX_VALUE, other?.first ?: Int.MAX_VALUE)
        first.filterTo(rest) { it.end >= start }
        rest.sortBy { it.end }
        addLonger(steps.flatMap { step -> step.longer.value.filter { it.end >= start } }, end = -1)
    }

    /** Whether everything from the token [end] on is the same as in the earlier chain. */
    fun isSameFrom(end: Int): Boolean {
        while (next < old.size && old[next].end < end) different = maxOf(different, old[next++].lastEnd)
        return end > different && next > lastChanged && next < old.size
    }

    fun joined(): List<Chain.Step> = steps + old.subList(next, old.size)

    /** Takes over the earlier step at the token [end] if it had the same [values] there. */
    fun repeats(end: Int, values: List<Candidate>): Boolean {
        val step =
            old.getOrNull(next)?.takeIf { it.end == end && !it.dependsOn(changes) && it.values.areSameAs(values) }
                ?: return false
        next++
        steps += step
        addLonger(step.longer.value, end)
        return true
    }

    /** Adds a new [step], which may still have the same longer values as the earlier one. */
    fun add(step: Chain.Step) {
        val before = old.getOrNull(next)?.takeIf { it.end == step.end }?.also { next++ }
        val same = before?.longer?.value?.takeIf { it.areSameAs(step.longer.value) }
        if (same == null) different = maxOf(different, step.lastEnd, before?.lastEnd ?: -1)
        steps += step
        addLonger(same ?: step.longer.value, step.end)
    }

    /** Adds the [longer] values to the [table] after the first ones with the same end. There is always a next [end]. */
    private fun addLonger(longer: List<Candidate>, end: Int) {
        val last = longer.maxOfOrNull { it.end } ?: rest.firstOrNull()?.end?.takeIf { table.endAfter(end) == null }
        while (last != null && rest.isNotEmpty() && rest.first().end <= last) table.add(rest.removeFirst())
        longer.forEach(table::add)
    }

    /** The ends from the first to the last one that differs between the two lists, or `null` if none does. */
    private fun differentEnds(values: List<Candidate>, earlier: List<Candidate>): IntRange? {
        if (values === earlier) return null
        val same = values.indices.find { it >= earlier.size || !values[it].isSameAs(earlier[it]) } ?: values.size
        val ends = (values.drop(same) + earlier.drop(same)).map { it.end }
        return if (ends.isEmpty()) null else ends.min()..ends.max()
    }
}
