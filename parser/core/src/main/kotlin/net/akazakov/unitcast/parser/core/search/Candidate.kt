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
     * Calls [action] for every candidate, those that end first come first. It may add candidates with a later
     * end. Of the good ones with one end only those of the cheapest types are used, the others are dropped.
     */
    fun forEachByEnd(action: (ScopeMatch<T>) -> Unit): Unit = forEachEnd { it.forEach(action) }

    /** As [forEachByEnd], for all candidates with one end together. */
    fun forEachEnd(action: (List<ScopeMatch<T>>) -> Unit) {
        var end = byEnd.firstEntry()?.key
        while (end != null) {
            prune(byEnd.getValue(end))
            action(byEnd.getValue(end).values.sortedBy { it.evidence.cost })
            end = byEnd.higherKey(end)
        }
    }

    fun toList(): List<ScopeMatch<T>> = byEnd.values.flatMap { it.values }

    private fun prune(sameEnd: LinkedHashMap<Any, ScopeMatch<T>>) {
        val good = sameEnd.entries.filter { it.value.error == null }.sortedBy { it.value.evidence.cost }
        val types = good.groupBy { typeOf(checkNotNull(it.value.value)) }.values
        types.drop(Limits.CANDIDATES).flatten().forEach { sameEnd.remove(it.key) }
    }

    private fun ScopeMatch<T>.with(evidence: Evidence) = ScopeMatch(end, value, error, evidence)
}
