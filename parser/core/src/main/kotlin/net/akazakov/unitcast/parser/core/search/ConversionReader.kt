package net.akazakov.unitcast.parser.core.search

import net.akazakov.unitcast.parser.core.Reason
import net.akazakov.unitcast.parser.core.rule.LiteralScope
import net.akazakov.unitcast.parser.core.rule.ScopeMatch
import net.akazakov.unitcast.parser.core.rule.TargetMatch
import net.akazakov.unitcast.parser.core.rule.ValueType
import net.akazakov.unitcast.parser.core.token.ARROW
import net.akazakov.unitcast.parser.core.tree.Target

/** Reads what follows a value to say how it has to be shown. */
internal class ConversionReader(
    private val state: SearchState,
    private val units: UnitReader,
    private val parts: RuleParts,
    private val scopeAt: (Int) -> LiteralScope,
) {
    private val tokens = state.tokens

    /** The value [left], which starts at [start], converted into each target that follows it. */
    fun convert(start: Int, left: Candidate): List<Candidate> {
        val words = parts.conversions.mapNotNull { state.words.roleAt(left.end, it.role)?.end }
        val sign = listOf(left.end + 1).filter { tokens.isSymbol(left.end, ARROW) }
        // A word that converts may also name a unit, but then the query is not finished yet.
        val adjacent = if (words.isEmpty()) adjacentTargets(left) else emptyList()
        return ((words + sign).distinct().flatMap { targetsAt(it) } + adjacent).map { target ->
            state.budget.step()
            converted(start, left, target)
        }
    }

    /** The last unit of the query if it stands directly after a quantity of the same dimension. */
    private fun adjacentTargets(left: Candidate): List<ScopeMatch<Target>> {
        val type = left.value?.type?.takeIf { parts.hasAdjacentTargets && it.kind == ValueType.Kind.Quantity }
        return if (type == null) {
            emptyList()
        } else {
            units.unitsAt(left.end)
                .filter { it.end >= tokens.size && it.value?.type?.dimension == type.dimension }
                .mapNotNull { unit -> unit.value?.toTarget()?.let { good(unit.end, it, unit.evidence) } }
        }
    }

    private fun converted(start: Int, left: Candidate, right: ScopeMatch<Target>): Candidate {
        val evidence = left.evidence + right.evidence
        val value = left.value
        val target = right.value
        return if (value == null || target == null) {
            broken(right.end, checkNotNull(worstOf(left, right)), evidence)
        } else {
            val outcome = state.context.algebra.convert(value, target, tokens.span(start, right.end))
            state.candidate(start, right.end, outcome, evidence)
        }
    }

    private fun targetsAt(start: Int): List<ScopeMatch<Target>> {
        if (start >= tokens.size) return listOf(broken(tokens.size, state.incomplete, Evidence.None))
        val inUnits = units.unitsAt(start).map { unit ->
            val target = unit.value?.toTarget()
            val error = unit.error ?: state.failure(Reason.Syntax, start, unit.end).takeIf { target == null }
            ScopeMatch<Target>(unit.end, target, error, unit.evidence)
        }
        val scope = scopeAt(start)
        val inOtherForms = parts.targets.flatMap { it.read(scope) }.map { match ->
            when (match) {
                is TargetMatch.Found -> good(match.end, match.target, Evidence.None)

                is TargetMatch.Rejected ->
                    broken(match.end, state.failure(match.reason, start, match.end), Evidence.None)
            }
        }
        return (inUnits + inOtherForms).also { if (it.isEmpty()) state.stopAt(start) }
    }
}
