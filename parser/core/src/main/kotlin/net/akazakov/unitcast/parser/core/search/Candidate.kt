package net.akazakov.unitcast.parser.core.search

import net.akazakov.unitcast.parser.core.ParseError
import net.akazakov.unitcast.parser.core.rule.Operand
import net.akazakov.unitcast.parser.core.rule.ScopeMatch
import java.util.TreeMap

/** A way to read the text from some position up to a token: a value, or the reason why there is none. */
internal typealias Candidate = ScopeMatch<Operand>

internal fun <T : Any> good(end: Int, value: T, evidence: Evidence): ScopeMatch<T> =
    ScopeMatch(end, value, error = null, evidence)

internal fun broken(end: Int, error: ParseError, evidence: Evidence): ScopeMatch<Nothing> =
    ScopeMatch(end, value = null, error, evidence)

/** The more helpful one of the failures of two parts, or `null` if both are good. */
internal fun worstOf(first: ScopeMatch<*>, second: ScopeMatch<*>): ParseError? =
    listOfNotNull(first.error, second.error).minByOrNull { it.reason.precedence }

/** Whether both are the same way to read the same text, so that whatever continues them has the same result. */
internal fun Candidate.isSameAs(other: Candidate): Boolean = this === other || (
    end == other.end && error == other.error && evidence.isSameAs(other.evidence) && value.isSameAs(other.value)
    )

internal fun List<Candidate>.areSameAs(others: List<Candidate>): Boolean =
    this === others || (size == others.size && indices.all { this[it].isSameAs(others[it]) })

internal fun List<Candidate>.withoutFailures(): List<Candidate> = filter { it.error == null }

private fun Operand?.isSameAs(other: Operand?): Boolean = this === other || (
    this != null && other != null && type == other.type && isGrouped == other.isGrouped && lateness == other.lateness &&
        isForEach == other.isForEach &&
        node == other.node && chain.size == other.chain.size &&
        chain.indices.all { chain[it].isSameAs(other.chain[it]) }
    )

/**
 * Candidates with the same start.
 *
 * Of two candidates with the same end and the same [typeOf] only the cheaper one stays, together with the
 * readings of both. The number of candidates therefore does not grow with the number of combinations.
 * Where a [detail] still matters, it has to be the same as well.
 */
internal class CandidateTable<T : Any>(private val typeOf: (T) -> Any, private val detail: (T) -> Any? = { null }) {
    private val byEnd = TreeMap<Int, LinkedHashMap<Any, ScopeMatch<T>>>()

    fun add(candidate: ScopeMatch<T>) {
        val value = candidate.value
        val key = if (value != null) typeOf(value) to detail(value) else checkNotNull(candidate.error).reason
        val sameEnd = byEnd.getOrPut(candidate.end) { LinkedHashMap() }
        val known = sameEnd[key]
        sameEnd[key] =
            when {
                known == null -> candidate
                candidate.evidence.cost < known.evidence.cost -> candidate.with(known.evidence.or(candidate.evidence))
                else -> known.with(known.evidence.or(candidate.evidence))
            }
    }

    /**
     * Calls [action] for every candidate, those that end first go first. It may add candidates with a later
     * end. Of the good ones with one end only those of the cheapest types are used, the others are dropped.
     */
    inline fun forEachByEnd(action: (ScopeMatch<T>) -> Unit): Unit =
        forEachEnd { _, sameEnd -> sameEnd.sortedBy { it.evidence.cost }.forEach(action) }

    /** As [forEachByEnd], for all candidates with one end together, in the order in which they were added. */
    inline fun forEachEnd(action: (Int, List<ScopeMatch<T>>) -> Unit) {
        var end = firstEnd()
        while (end != null) {
            action(end, bestAt(end))
            end = endAfter(end)
        }
    }

    fun firstEnd(): Int? = byEnd.firstEntry()?.key

    fun endAfter(end: Int): Int? = byEnd.higherKey(end)

    /** The candidates with this [end] without those of the most expensive types. */
    fun bestAt(end: Int): List<ScopeMatch<T>> = byEnd.getValue(end).also(::prune).values.toList()

    fun toList(): List<ScopeMatch<T>> = byEnd.values.flatMap { it.values }

    private fun prune(sameEnd: LinkedHashMap<Any, ScopeMatch<T>>) {
        if (sameEnd.size <= Limits.CANDIDATES) return
        val good = sameEnd.entries.filter { it.value.error == null }.sortedBy { it.value.evidence.cost }
        val types = good.groupBy { typeOf(checkNotNull(it.value.value)) }.values
        types.drop(Limits.CANDIDATES).flatten().forEach { sameEnd.remove(it.key) }
    }

    private fun ScopeMatch<T>.with(evidence: Evidence) = ScopeMatch(end, value, error, evidence)
}
