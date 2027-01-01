package net.akazakov.unitcast.parser.core.search

import net.akazakov.unitcast.parser.core.Reason
import net.akazakov.unitcast.parser.core.rule.ScopeMatch
import net.akazakov.unitcast.parser.core.rule.UnitListPart
import net.akazakov.unitcast.parser.core.rule.WrittenUnit
import net.akazakov.unitcast.parser.core.token.Token
import net.akazakov.unitcast.parser.core.tree.Target
import net.akazakov.unitcast.parser.core.tree.UnitExpression

/** Reads several units as the form of one answer, as in `bloops + blips` and `bloops/3 zorks + blips/3 zorks`. */
internal class UnitListReader(
    private val state: SearchState,
    private val targets: UnitTargetReader,
    private val parts: List<UnitListPart>,
    private val endings: Endings,
) {
    private val tokens = state.tokens

    /**
     * Two or more units with a constant ratio, as long as the list goes on. If the value before them is not a quantity,
     * one of them has to be a unit that has its meaning without another one.
     */
    fun targetsAt(start: Int, hasQuantity: Boolean): List<ScopeMatch<Target>> = listsAt(start)
        .filter { list -> hasQuantity || list.value?.all { it.isPart } != true }
        .map { list ->
            val target = list.value?.let(::targetOf)
            val error = list.error ?: state.failure(Reason.Syntax, start, list.end).takeIf { target == null }
            ScopeMatch(list.end, target, error, list.evidence)
        }

    /** Whether a sign or a word at [index] says that one more unit follows. */
    fun goesOnAt(index: Int): Boolean = nextAt(index) > index

    private fun targetOf(list: List<WrittenUnit>): Target? {
        val units = list.map { it.toTarget()?.expression ?: return null }
            .groupBy { unit -> unit.factors.map { it.unit to it.exponent } }.values.map(::onceOf)
        return units.singleOrNull()?.let { Target.Unit(it) } ?: Target.Units(units)
    }

    /** A unit that is there several times counts once, and comes from all these words. */
    private fun onceOf(same: List<UnitExpression>): UnitExpression {
        val factors = same.first().factors.mapIndexed { index, factor ->
            factor.copy(span = factor.span.union(same.last().factors[index].span))
        }
        return UnitExpression(factors)
    }

    private fun listsAt(start: Int): List<ScopeMatch<List<WrittenUnit>>> {
        val table = CandidateTable<List<WrittenUnit>>({ it.first().type.dimension }, { it.first().expression.standard })
        val finished = mutableListOf<ScopeMatch<List<WrittenUnit>>>()
        targets.targetsAt(start).forEach { unit ->
            unit.value?.let { table.add(good(unit.end, listOf(it), unit.evidence)) }
        }
        table.forEachByEnd { list ->
            state.budget.step()
            val longer = list.value?.let { longerLists(start, it, list) }.orEmpty()
            if (longer.isEmpty()) finished += list else longer.forEach(table::add)
        }
        return finished.filter { it.value?.size != 1 }
    }

    private fun longerLists(
        start: Int,
        list: List<WrittenUnit>,
        match: ScopeMatch<*>,
    ): List<ScopeMatch<List<WrittenUnit>>> {
        val index = nextAt(match.end)
        val isAnnounced = index > match.end
        val next = targets.targetsAt(index)
        // In `5 blips in zorks`, where `in` also names a unit, it only begins a list if nothing else is possible.
        val isDoubtful = !isAnnounced && list.size == 1 && isConversion(start, match.end)
        val evidence = if (isDoubtful) match.evidence + Evidence.lastResort() else match.evidence
        val longer = next.mapNotNull { unit ->
            unit.value?.takeIf { it.fits(list.first()) && (isAnnounced || !isConversion(index, unit.end)) }
                ?.let { good(unit.end, list + it, evidence + unit.evidence) }
        }
        return when {
            longer.isNotEmpty() || !isAnnounced -> longer

            index >= tokens.size -> listOf(broken(index, state.incomplete, match.evidence))

            else -> next.map {
                val error = it.error ?: state.failure(Reason.IncompatibleUnits, start, it.end)
                broken(it.end, error, match.evidence + it.evidence)
            }
        }
    }

    /** Whether the word at [index], which also names a unit up to the token [end], converts into what follows it. */
    private fun isConversion(index: Int, end: Int): Boolean = end < tokens.size && endings.converts(index)

    /** Where the next unit begins if a list goes on at [index]. Prefer a conversion if both readings fit. */
    private fun nextAt(index: Int): Int {
        val sign = tokens[index] as? Token.Symbol
        val next = if (parts.any { sign?.text in it.signs }) index + 1 else index
        val word = parts.firstNotNullOfOrNull { state.words.roleAt(next, it.role) }?.takeIf { !endings.converts(next) }
        return word?.end ?: next
    }

    private fun WrittenUnit.fits(other: WrittenUnit): Boolean =
        type.dimension == other.type.dimension && expression.standard == other.expression.standard
}
