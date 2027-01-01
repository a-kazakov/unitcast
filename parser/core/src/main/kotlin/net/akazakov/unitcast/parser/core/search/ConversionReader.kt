package net.akazakov.unitcast.parser.core.search

import net.akazakov.unitcast.parser.core.Reason
import net.akazakov.unitcast.parser.core.rule.LiteralScope
import net.akazakov.unitcast.parser.core.rule.Operand
import net.akazakov.unitcast.parser.core.rule.Outcome
import net.akazakov.unitcast.parser.core.rule.ScopeMatch
import net.akazakov.unitcast.parser.core.rule.TargetMatch
import net.akazakov.unitcast.parser.core.rule.ValueType
import net.akazakov.unitcast.parser.core.rule.valueType
import net.akazakov.unitcast.parser.core.token.ARROW
import net.akazakov.unitcast.parser.core.token.inUnit
import net.akazakov.unitcast.parser.core.tree.Convert
import net.akazakov.unitcast.parser.core.tree.Target
import net.akazakov.unitcast.parser.core.tree.UnitExpression
import net.akazakov.unitcast.parser.core.tree.unit
import net.akazakov.unitcast.parser.core.tree.unitFactors

/** Reads what follows a value to say how it has to be shown. */
internal class ConversionReader(
    private val state: SearchState,
    units: UnitReader,
    private val parts: RuleParts,
    private val scopeAt: (Int) -> LiteralScope,
) {
    private val tokens = state.tokens
    private val endings = Endings(state, units, parts)
    private val unitTargets = UnitTargetReader(state, units, parts.unitJoins, parts.conversions)
    private val unitLists = UnitListReader(state, unitTargets, parts.unitLists, endings)

    /** Whether a word for a conversion or a target stands at [index]. */
    fun followAt(index: Int): Boolean = wordsAt(index).isNotEmpty() ||
        listOf(true, false).any { targetsAfter(index, hasQuantity = it, isAdjacent = true).isNotEmpty() }

    /** The ends of the words and signs for a conversion at [index]. */
    private fun wordsAt(index: Int): List<Int> {
        val words = parts.conversions.mapNotNull { state.words.roleAt(index, it.role)?.end }
        val sign = listOf(index + 1).filter { tokens.isSymbol(index, ARROW) }
        return (words + sign).distinct()
    }

    /** The value [left], which starts at [start], converted into each target that follows it. */
    fun convert(start: Int, left: Candidate): List<Candidate> {
        val ends = wordsAt(left.end)
        val named = ends.flatMap { targetsAt(it, left) }.map { converted(start, left, it) }
        // A word that converts may also name a unit. It is one if nothing follows it and the value converts to it, but
        // no other word changes its meaning for that: then the query is not finished yet. It is also one if it begins a
        // list of units.
        val isLast = ends.all { it >= tokens.size } && left.evidence.cost == 0
        val isFree = isLast || ends.all(unitLists::goesOnAt)
        val isAdjacent = isFree && parts.hasAdjacentTargets && left.error == null
        return if (isAdjacent) adjacent(start, left).ifEmpty { named } else named
    }

    /**
     * The value converted into a target that ends the query directly after it, if that is possible. After another
     * target it is rather one more unit of that one.
     */
    private fun adjacent(start: Int, left: Candidate): List<Candidate> {
        val value = if (left.value?.node is Convert) {
            good(left.end, left.value, left.evidence + Evidence.lastResort())
        } else {
            left
        }
        // A unit after a number is that of the number, if its form does not say that something is converted to it.
        val isAmount = endings.endsWithNumber(left) && state.words.roleAt(left.end, inUnit) == null
        // A word that could convert the value does not become its unit for that.
        val doubt = if (endings.converts(left.end - 1)) Evidence.of(Likelihood.SecondReading) else Evidence.None
        return targetsAfter(left.end, left.takesParts, isAdjacent = true)
            .filterNot { it.value?.unit != null && isAmount }
            .filter { it.end >= tokens.size && it.error == null }
            .map { converted(start, value, ScopeMatch(it.end, it.value, it.error, it.evidence + doubt)) }
            .filter { it.error == null }
    }

    private fun converted(start: Int, left: Candidate, right: ScopeMatch<Target>): Candidate {
        state.budget.step()
        val evidence = left.evidence + right.evidence
        val value = left.value
        val target = right.value
        return if (value == null || target == null) {
            broken(right.end, checkNotNull(worstOf(left, right)), evidence)
        } else {
            val outcome = state.context.algebra.convert(value, target, tokens.span(start, right.end))
            val chain = if (value.node is Convert) Evidence.of(Likelihood.ChainedConversion) else Evidence.None
            val likelihood = Evidence.of(likelihoodOf(outcome, value, target))
            state.candidate(start, right.end, outcome, evidence + chain + likelihood)
        }
    }

    private fun likelihoodOf(outcome: Outcome, value: Operand, target: Target): Likelihood {
        val result = (outcome as? Outcome.Accepted)?.operand
        val shown = (result?.node as? Convert)?.target
        val isPartial = shown != target
        val isInverse = result != null && result.type.dimension != value.type.dimension
        return when {
            result == null -> Likelihood.Exact
            shown?.unit?.addsAngle(value.type, isInverse) == true -> Likelihood.ConversionOfRatio
            isPartial && value.type.isNoRate -> Likelihood.ConversionOfRatio
            isPartial && shown?.unit.isUnitOf(value) -> Likelihood.SameUnits
            isPartial -> Likelihood.PartialConversion
            isInverse -> Likelihood.InverseConversion
            shown.unit?.isUnusualFor(value) == true -> Likelihood.UnusualQuotient
            else -> Likelihood.Exact
        }
    }

    /**
     * Whether a unit below the line has no constant ratio to others, or the [value] has its own unit above the line
     * and that one usually stands below.
     */
    private fun UnitExpression.isUnusualFor(value: Operand): Boolean {
        val (above, below) = factors.partition { it.exponent > 0 }
        val isRepeated = value.node.unitFactors().any { it.unit == above.singleOrNull()?.unit && it.exponent > 0 }
        return below.any { it.unit.standard != null } ||
            (isRepeated && below.isNotEmpty() && above.single().unit.dimension in state.context.usualDenominators)
    }

    private fun targetsAt(start: Int, value: Candidate): List<ScopeMatch<Target>> {
        if (start >= tokens.size) return listOf(broken(tokens.size, state.incomplete, Evidence.None))
        return targetsAfter(start, value.takesParts, isAdjacent = false).also { if (it.isEmpty()) state.stopAt(start) }
    }

    /** A unit that needs a quantity next to it has one in this. */
    private val Candidate.takesParts: Boolean get() = value?.type?.takesParts == true

    private fun targetsAfter(start: Int, hasQuantity: Boolean, isAdjacent: Boolean): List<ScopeMatch<Target>> =
        state.findings.targets(hasQuantity, isAdjacent).getOrPut(start) { targetsNow(start, hasQuantity, isAdjacent) }

    private fun targetsNow(start: Int, hasQuantity: Boolean, isAdjacent: Boolean): List<ScopeMatch<Target>> {
        val inUnits = unitTargets.targetsAt(start).filter { hasQuantity || it.value?.isPart != true }.map { unit ->
            val target = unit.value?.toTarget()
            val error = unit.error ?: state.failure(Reason.Syntax, start, unit.end).takeIf { target == null }
            ScopeMatch<Target>(unit.end, target, error, unit.evidence)
        }
        val inSeveralUnits = unitLists.targetsAt(start, hasQuantity)
        val scope = scopeAt(start)
        val usable = parts.targets.filterNot { isAdjacent && it.needsWord }
        val inOtherForms = usable.flatMap { it.read(scope) }.map { match ->
            when (match) {
                is TargetMatch.Found -> good(match.end, match.target, Evidence.None)

                is TargetMatch.Rejected ->
                    broken(match.end, state.failure(match.reason, start, match.end), Evidence.None)
            }
        }
        return inUnits + inSeveralUnits + inOtherForms
    }
}

/**
 * Whether this target has a unit of angles that the [value] has not: it fits always, having no dimension. Nor does
 * anybody ask for angles for each few zorks instead of zorks.
 */
private fun UnitExpression.addsAngle(value: ValueType, isInverse: Boolean): Boolean {
    val type = valueType()
    return (type.denominators.any { it.isNone } && value.denominators.none { it.isNone }) ||
        (isInverse && type.numerators.any { it.isNone } && factors.any { !it.unit.isSingle })
}

private fun UnitExpression?.isUnitOf(value: Operand): Boolean =
    this?.factors?.mapTo(HashSet()) { it.unit to it.exponent } ==
        value.node.unitFactors().mapTo(HashSet()) { it.unit to it.exponent }
