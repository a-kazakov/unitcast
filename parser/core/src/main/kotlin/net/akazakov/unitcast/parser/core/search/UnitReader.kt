package net.akazakov.unitcast.parser.core.search

import net.akazakov.unitcast.parser.core.Reason
import net.akazakov.unitcast.parser.core.catalog.Dimension
import net.akazakov.unitcast.parser.core.rule.ConversionPart
import net.akazakov.unitcast.parser.core.rule.ScopeMatch
import net.akazakov.unitcast.parser.core.rule.UnitJoinPart
import net.akazakov.unitcast.parser.core.rule.ValueType
import net.akazakov.unitcast.parser.core.rule.WrittenUnit
import net.akazakov.unitcast.parser.core.token.Token
import net.akazakov.unitcast.parser.core.token.WordUse
import net.akazakov.unitcast.parser.core.token.constantAt
import net.akazakov.unitcast.parser.core.tree.Operator
import net.akazakov.unitcast.parser.core.tree.UnitExpression
import net.akazakov.unitcast.parser.core.tree.UnitFactor
import java.math.BigDecimal
import kotlin.math.abs

/** Reads units: a name with an exponent, and quotients and products of such names. */
internal class UnitReader(
    private val state: SearchState,
    private val names: UnitNameReader,
    joins: List<UnitJoinPart>,
    conversions: List<ConversionPart>,
) {
    private val tokens = state.tokens
    private val joins = UnitJoins(state, joins, conversions)

    /** Single names of units with their exponents. */
    val powers: UnitPowerReader = UnitPowerReader(state, names)
    val numbered: NumberedNames = NumberedNames(tokens, names, powers)

    /**
     * All readings of the unit that starts at [start]. The longest expression is always taken; a shorter one
     * is only offered if what follows is not a unit.
     */
    fun unitsAt(start: Int): List<ScopeMatch<WrittenUnit>> =
        state.findings.units.getOrPut(start) { withFollowingUnits(powers.at(start)) }

    /** The units that may be written before a number. Whether there is one is for the caller to see. */
    fun unitsBeforeNumber(start: Int): List<ScopeMatch<WrittenUnit>> = names.namesAt(start, isBeforeNumber = true)
        .filter { it.end < tokens.size }
        .map { good(it.end, it.toUnit(), it.evidence) }

    /**
     * The units that follow the number before [end] if the [first] unit stands before this number: one that divides, as
     * in `each zork 5 bloops`, needs another one, and the same unit may stand there again.
     */
    fun unitsAround(first: ScopeMatch<WrittenUnit>, end: Int): List<ScopeMatch<WrittenUnit>> {
        val before = checkNotNull(first.value)
        val divides = before.expression.factors.all { it.exponent < 0 }
        return unitsAt(end).mapNotNull { next ->
            val after = next.value
            when {
                after == null -> null
                divides -> joined(after, first.evidence, good(next.end, before, next.evidence), sign = 1)
                after.toReading() == before.toReading() -> good(next.end, before, first.evidence + next.evidence)
                else -> null
            }
        }
    }

    /** The units after the slash at the token before [start]. Only the first of them divides the number. */
    fun divisorsAt(start: Int): List<ScopeMatch<WrittenUnit>> =
        withFollowingUnits(dividing(start).mapNotNull { joined(left = null, Evidence.None, it, sign = -1) })

    /** Whether a slash or a word that divides units stands at [index]. */
    fun dividesAt(index: Int): Boolean = joins.at(index)?.let { it.sign < 0 } == true

    /** The units that divide a value of the type [left] before [index], after a slash or a word that divides units. */
    fun divisorsAfter(index: Int, left: ValueType?): List<ScopeMatch<WrittenUnit>> =
        joins.at(index)?.takeIf { it.sign < 0 }?.let { join ->
            divisorsAt(join.end).map { unit ->
                unit.with(join.evidenceBetween(left, unit.value?.type?.denominators))
            }
        }.orEmpty()

    /** What can stand directly after a slash: a group, a name, or a name that begins with a number. */
    private fun dividing(start: Int): List<ScopeMatch<WrittenUnit>> = when {
        tokens.isSymbol(start, "(") -> groupsAt(start) + numbered.groupedQuotientsAt(start)
        tokens[start] is Token.Number -> numbered.at(start)
        else -> powers.at(start)
    }

    /** Continues each of the [units] with the quotients and products that follow it. */
    fun withFollowingUnits(units: List<ScopeMatch<WrittenUnit>>): List<ScopeMatch<WrittenUnit>> {
        val table = CandidateTable<WrittenUnit>({ it.type }, detail = { it.expression.standard })
        val finished = mutableListOf<ScopeMatch<WrittenUnit>>()
        units.forEach(table::add)
        table.forEachByEnd { unit ->
            state.budget.step()
            val value = unit.value
            val longer = if (value == null) emptyList() else longerUnits(value, unit)
            val isClear = joins.at(unit.end)?.isAmbiguous == false
            if (!isClear || longer.none { !it.evidence.isUnlikelyAfter(unit.evidence) }) finished += unit
            longer.forEach(table::add)
        }
        return finished
    }

    private fun longerUnits(left: WrittenUnit, match: ScopeMatch<WrittenUnit>): List<ScopeMatch<WrittenUnit>> {
        val join = joins.at(match.end) ?: return emptyList()
        val next = if (join.sign < 0) dividing(join.end) else powers.at(join.end)
        val longer = next.mapNotNull { right ->
            val evidence = join.evidenceBetween(left.type, right.value?.type?.numerators)
            joined(left, match.evidence + evidence, right, join.sign)
        }
        val isOpen = next.isEmpty() && !join.isAmbiguous && join.sign < 0 && join.end >= tokens.size
        return if (isOpen) listOf(broken(join.end, state.incomplete, match.evidence)) else longer
    }

    private fun joined(
        left: WrittenUnit?,
        evidence: Evidence,
        next: ScopeMatch<WrittenUnit>,
        sign: Int,
    ): ScopeMatch<WrittenUnit>? {
        val right = next.value
        return when {
            right == null -> broken(next.end, checkNotNull(next.error), evidence + next.evidence)

            // Only a whole quantity can be a part of another one.
            right.isPart || left?.isPart == true -> null

            // The word for the number would end up in the middle of the unit.
            right.count.compareTo(BigDecimal.ONE) != 0 -> null

            else -> {
                val factors = right.expression.factors.map { it.copy(exponent = it.exponent * sign) }
                val expression = UnitExpression(left?.expression?.factors.orEmpty() + factors)
                state.budget.check(expression.factors.size <= Limits.UNIT_FACTORS)
                good(next.end, WrittenUnit(expression, left?.count ?: BigDecimal.ONE), evidence + next.evidence)
            }
        }
    }

    /** Units in parentheses. */
    private fun groupsAt(start: Int): List<ScopeMatch<WrittenUnit>> = state.budget.nested {
        unitsAt(start + 1).mapNotNull { unit ->
            when {
                unit.error != null -> unit
                unit.end >= tokens.size -> broken(tokens.size, state.incomplete, unit.evidence)
                tokens.isSymbol(unit.end, ")") -> ScopeMatch(unit.end + 1, unit.value, unit.error, unit.evidence)
                else -> null
            }
        }
    }
}

private fun ScopeMatch<WrittenUnit>.with(other: Evidence) = ScopeMatch(end, value, error, evidence + other)

private fun WrittenUnit.toReading() = expression.factors.map { it.unit to it.exponent } to count

/** Reads one name of a unit with its exponent. */
internal class UnitPowerReader(private val state: SearchState, private val names: UnitNameReader) {
    private val exponents = UnitExponentReader(state.tokens, state.words)

    fun at(start: Int): List<ScopeMatch<WrittenUnit>> = state.findings.powersOfUnits.getOrPut(start) {
        val prefix = state.words.find<WordUse.PowerPrefix, Int>(start) { it.exponent }
        val plain = names.namesAt(start).mapNotNull { power(start, it, prefixExponent = 1) }
        val prefixed = prefix?.let { word -> names.namesAt(word.end).mapNotNull { power(start, it, word.value) } }
        plain + prefixed.orEmpty()
    }

    /** The [name] that starts at [start] with the exponent after it, if there is one, and the one before it. */
    fun power(start: Int, name: UnitName, prefixExponent: Int): ScopeMatch<WrittenUnit>? {
        val suffix = exponents.exponentAt(name.end)
        val end = suffix?.end ?: name.end
        val exponent = if (suffix == null) 1 else suffix.value ?: 0
        val isCount = name.spelling.reading.count.compareTo(BigDecimal.ONE) != 0
        return when {
            abs(exponent) !in 1..MAX_EXPONENT ->
                broken(end, state.failure(Reason.InvalidNumber, start, end), name.evidence)

            (isCount || name.spelling.isPart) && exponent * prefixExponent != 1 -> null

            else -> good(end, name.toUnit(prefixExponent, exponent), name.evidence)
        }
    }

    private companion object {
        const val MAX_EXPONENT = 999
    }
}

/** What stands between two units. */
internal class UnitJoins(
    private val state: SearchState,
    private val parts: List<UnitJoinPart>,
    private val conversions: List<ConversionPart>,
) {
    class Join(
        private val start: Int,
        val end: Int,
        /** 1 if the next unit is multiplied, -1 if it divides. */
        val sign: Int,
        private val kind: Kind,
    ) {
        /** Whether it may also be no join. */
        val isAmbiguous: Boolean get() = kind == Kind.BeforeConstant || kind == Kind.ConvertingWord

        /** How likely it joins the [left] side and a unit of the dimensions [right] after it. */
        fun evidenceBetween(left: ValueType?, right: List<Dimension>?): Evidence {
            // A word rather cancels what is below the line than divides by it again.
            val isBelow = right.orEmpty().any { it in left?.denominators.orEmpty() }
            val isAbove = right.orEmpty().any { it in left?.numerators.orEmpty() }
            return when (kind) {
                Kind.Sign -> Evidence.None
                Kind.BeforeConstant -> Evidence.lastResort()
                Kind.Word -> if (isBelow) Evidence.lastResort() else Evidence.None
                Kind.ConvertingWord if isBelow -> Evidence.lastResort()
                Kind.ConvertingWord if isAbove -> Evidence.of(Likelihood.JoinedSameUnits, start)
                Kind.ConvertingWord -> Evidence.of(Likelihood.JoinedUnits, start)
            }
        }
    }

    enum class Kind {
        Sign,

        /** A sign that rather belongs to the constant after it. */
        BeforeConstant,
        Word,

        /** A word that also introduces the target of a conversion. */
        ConvertingWord,
    }

    fun at(index: Int): Join? {
        val tokens = state.tokens
        val word = parts.firstNotNullOfOrNull { state.words.roleAt(index, it.role) }.takeUnless { endsValueAt(index) }
        return when {
            tokens.isSymbol(index, "/") -> Join(index, index + 1, sign = -1, signBefore(index + 1))

            word != null -> {
                val converts = conversions.any { state.words.roleAt(index, it.role) != null }
                Join(index, word.end, sign = -1, if (converts) Kind.ConvertingWord else Kind.Word)
            }

            tokens.isSymbol(index, "*") && tokens[index + 1] !is Token.Number ->
                Join(index, index + 1, sign = 1, signBefore(index + 1))

            else -> null
        }
    }

    /** Whether a word at [index] that can end a value does so, also if its beginning is another word. */
    private fun endsValueAt(index: Int): Boolean = parts.filter { it.canEnd }.any { part ->
        state.words.roleAt(index, part.role)?.let { it.end == state.tokens.size || convertsAt(it.end) } == true
    }

    /** Whether a word for a conversion stands at [index] and has a target. Before an operator it is rather a unit. */
    private fun convertsAt(index: Int): Boolean =
        conversions.mapNotNull { state.words.roleAt(index, it.role)?.end }.any { end ->
            val isEnd = end >= state.tokens.size || state.tokens.isSymbol(end, ")")
            !isEnd && Operator.entries.none { state.operatorEnd(end, it) != null }
        }

    private fun signBefore(index: Int): Kind {
        val start = (index..<state.tokens.size).firstOrNull { !state.tokens.isSymbol(it, "(") }
        val isConstant = start != null && state.words.constantAt(start) != null
        return if (isConstant) Kind.BeforeConstant else Kind.Sign
    }
}
