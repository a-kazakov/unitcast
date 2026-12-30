package net.akazakov.unitcast.parser.core.search

import net.akazakov.unitcast.parser.core.Reason
import net.akazakov.unitcast.parser.core.rule.ScopeMatch
import net.akazakov.unitcast.parser.core.rule.UnitJoinPart
import net.akazakov.unitcast.parser.core.rule.WrittenUnit
import net.akazakov.unitcast.parser.core.token.Token
import net.akazakov.unitcast.parser.core.token.WordUse
import net.akazakov.unitcast.parser.core.tree.UnitExpression
import net.akazakov.unitcast.parser.core.tree.UnitFactor
import java.math.BigDecimal
import kotlin.math.abs

/** Reads units: a name with an exponent, and quotients and products of such names. */
internal class UnitReader(
    private val state: SearchState,
    private val names: UnitNameReader,
    joins: List<UnitJoinPart>,
) {
    private val tokens = state.tokens
    private val joins = UnitJoins(state, joins)
    private val exponents = UnitExponentReader(tokens, state.words)
    private val expressions = HashMap<Int, List<ScopeMatch<WrittenUnit>>>()
    private val powers = HashMap<Int, List<ScopeMatch<WrittenUnit>>>()

    /**
     * All readings of the unit that starts at [start]. The longest expression is always taken; a shorter one
     * is only offered if what follows is not a unit.
     */
    fun unitsAt(start: Int): List<ScopeMatch<WrittenUnit>> =
        expressions.getOrPut(start) { withFollowingUnits(powersAt(start)) }

    /** The units that may be written before a number. Whether there is one is for the caller to see. */
    fun unitsBeforeNumber(start: Int): List<ScopeMatch<WrittenUnit>> = names.namesAt(start, isBeforeNumber = true)
        .filter { it.end < tokens.size }
        .map { good(it.end, it.toUnit(exponent = 1), it.evidence) }

    /** The units after the slash at the token before [start]. Only the first of them divides the number. */
    fun divisorsAt(start: Int): List<ScopeMatch<WrittenUnit>> =
        withFollowingUnits(dividing(start).mapNotNull { joined(left = null, Evidence.None, it, sign = -1) })

    /** The units that divide a value which ends before [index], after a slash or a word that divides units. */
    fun divisorsAfter(index: Int): List<ScopeMatch<WrittenUnit>> =
        joins.at(index)?.takeIf { it.sign < 0 }?.let { divisorsAt(it.end) }.orEmpty()

    /** What can stand directly after a slash: a group, a name, or a name that begins with a number. */
    private fun dividing(start: Int): List<ScopeMatch<WrittenUnit>> = when {
        tokens.isSymbol(start, "(") -> groupsAt(start)

        tokens[start] is Token.Number -> names.numberedNamesAt(start).mapNotNull {
            power(start, it, prefixExponent = 1)
        }

        else -> powersAt(start)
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
            if (longer.isEmpty()) finished += unit else longer.forEach(table::add)
        }
        return finished
    }

    private fun longerUnits(left: WrittenUnit, match: ScopeMatch<WrittenUnit>): List<ScopeMatch<WrittenUnit>> {
        val join = joins.at(match.end) ?: return emptyList()
        val next = if (join.sign < 0) dividing(join.end) else powersAt(join.end)
        val longer = next.mapNotNull { right -> joined(left, match.evidence, right, join.sign) }
        val isOpen = next.isEmpty() && join.sign < 0 && join.end >= tokens.size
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

    /** Names of units with their exponents. */
    fun powersAt(start: Int): List<ScopeMatch<WrittenUnit>> = powers.getOrPut(start) {
        val prefix = state.words.find<WordUse.PowerPrefix, Int>(start) { it.exponent }
        val plain = names.namesAt(start).mapNotNull { power(start, it, prefixExponent = 1) }
        val prefixed = prefix?.let { word -> names.namesAt(word.end).mapNotNull { power(start, it, word.value) } }
        plain + prefixed.orEmpty()
    }

    private fun power(start: Int, name: UnitName, prefixExponent: Int): ScopeMatch<WrittenUnit>? {
        val suffix = exponents.exponentAt(name.end)
        val end = suffix?.end ?: name.end
        val exponent = if (suffix == null) 1 else suffix.value ?: 0
        val isCount = name.spelling.reading.count.compareTo(BigDecimal.ONE) != 0
        return when {
            abs(exponent) !in 1..MAX_EXPONENT ->
                broken(end, state.failure(Reason.InvalidNumber, start, end), name.evidence)

            (isCount || name.spelling.isPart) && exponent * prefixExponent != 1 -> null

            else -> good(end, name.toUnit(exponent * prefixExponent), name.evidence)
        }
    }

    private companion object {
        const val MAX_EXPONENT = 999
    }
}

/** What stands between two units. */
internal class UnitJoins(private val state: SearchState, private val parts: List<UnitJoinPart>) {
    class Join(
        val end: Int,
        /** 1 if the next unit is multiplied, -1 if it divides. */
        val sign: Int,
    )

    fun at(index: Int): Join? {
        val tokens = state.tokens
        val word = parts.firstNotNullOfOrNull { state.words.roleAt(index, it.role) }
        return when {
            tokens.isSymbol(index, "/") -> Join(index + 1, sign = -1)
            word != null -> Join(word.end, sign = -1)
            tokens.isSymbol(index, "*") && tokens[index + 1] !is Token.Number -> Join(index + 1, sign = 1)
            else -> null
        }
    }
}
