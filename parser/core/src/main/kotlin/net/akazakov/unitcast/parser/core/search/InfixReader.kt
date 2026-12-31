package net.akazakov.unitcast.parser.core.search

import net.akazakov.unitcast.parser.core.language.WordRole
import net.akazakov.unitcast.parser.core.rule.Algebra
import net.akazakov.unitcast.parser.core.rule.InfixPart
import net.akazakov.unitcast.parser.core.rule.Level
import net.akazakov.unitcast.parser.core.rule.Operand
import net.akazakov.unitcast.parser.core.rule.Outcome
import net.akazakov.unitcast.parser.core.rule.PostfixLevel
import net.akazakov.unitcast.parser.core.rule.Trigger
import net.akazakov.unitcast.parser.core.rule.ValueType
import net.akazakov.unitcast.parser.core.token.QueryWords
import net.akazakov.unitcast.parser.core.token.Token
import net.akazakov.unitcast.parser.core.token.inUnit
import net.akazakov.unitcast.parser.core.tree.Convert
import net.akazakov.unitcast.parser.core.tree.Operator
import net.akazakov.unitcast.parser.core.tree.isBelowOne
import net.akazakov.unitcast.parser.core.tree.isNumberPerUnit

/** Reads chains of values that words, signs or nothing at all join on one level. */
internal class InfixReader(
    private val state: SearchState,
    private val units: UnitReader,
    private val conversions: ConversionReader,
    private val source: ExpressionSource,
    private val parts: RuleParts,
) {
    private val tokens = state.tokens
    private val context = state.context
    private val endings = Endings(state, units, parts)
    private val ranges = HourRanges(state.words, units, context.moments.clock)

    /** A way to continue a value: what may follow, and what the two mean together. */
    private class Continuation(
        val rights: List<Candidate>,
        val isWhole: Boolean = false,
        val evidence: Evidence = Evidence.None,
        /** The token after a minus sign, and nothing for anything else. */
        val afterMinus: Int? = null,
        val combine: (Operand, Operand) -> Outcome?,
    )

    fun chains(level: Level, start: Int): List<Candidate> {
        val table = if (level == Level.Join) neighbourTable() else operandTable()
        source.expressions(level.tighter, start).forEach(table::add)
        table.forEachEnd { lefts ->
            val longer = lefts.filter { it.end < tokens.size }.flatMap { extend(level, start, it) }
            withLateFallbacks(longer).forEach(table::add)
        }
        return withLateFallbacks(table.toList())
    }

    /**
     * All these candidates read one text. A fallback goes behind every earlier meaning with the same end, unless that
     * one needs a reading of a word that is far less likely.
     */
    private fun withLateFallbacks(candidates: List<Candidate>): List<Candidate> = candidates.map {
        val value = it.value
        val isLate = value != null && value.isFallback && !it.evidence.isLastResort && candidates.any { other ->
            val isEarlier = other.value != null && other.value.lateness < value.lateness
            other.end == it.end && isEarlier && !other.evidence.isFarBehind(it.evidence)
        }
        if (isLate) good(it.end, value, it.evidence + Evidence.lastResort()) else it
    }

    private fun extend(level: Level, start: Int, left: Candidate): List<Candidate> {
        val special = when (level) {
            Level.Neighbour -> withPostfixes(start, left)
            Level.Conversion -> conversions.convert(start, left)
            Level.Product -> dividedByUnits(start, left)
            else -> emptyList()
        }
        val (whole, others) = continuations(level, left.end).partition { it.isWhole }
        // A left side with an error decides nothing.
        val complete = whole.filter { left.error == null }.flatMap { combined(start, left, it) }
        // Neither does a longer one that is less likely than a shorter one.
        val cost = complete.minOfOrNull { it.evidence.cost } ?: 0
        val end = complete.filter { it.evidence.cost == cost && !endings.isOpen(it) }.maxOfOrNull { it.end } ?: 0
        // One that makes no sense as a whole makes none in parts either.
        val refused = complete.filter { it.error != null }.maxOfOrNull { it.end } ?: 0
        val isUsed = { right: Candidate ->
            right.end >= end || (right.end >= refused && (left.evidence + right.evidence).isLikelierThan(cost))
        }
        return special + complete.filter { it.end >= end } +
            others.flatMap { next -> combined(start, left, next, isUsed) }
    }

    private fun combined(
        start: Int,
        left: Candidate,
        next: Continuation,
        isUsed: (Candidate) -> Boolean = { true },
    ): List<Candidate> {
        val first = left.with(next.evidence)
        val rights = if (next.afterMinus == null) {
            next.rights
        } else {
            ranges.withoutDurations(left, source.expressions(Level.Product, start), next.afterMinus, next.rights)
        }
        return rights.filter(isUsed).mapNotNull { right ->
            state.budget.step()
            state.combine(start, first, right, next.combine)
        }
    }

    /** The whole value on the left for each one of the units after a slash. */
    private fun dividedByUnits(start: Int, left: Candidate): List<Candidate> =
        units.divisorsAfter(left.end, left.value?.type).mapNotNull { unit ->
            state.budget.step()
            val value = left.value
            val divisor = unit.value
            val fallback = if (value?.isFallback == true) Evidence.of(Likelihood.DividedFallback) else Evidence.None
            val evidence = left.evidence + unit.evidence + fallback
            if (value == null || divisor == null) {
                broken(unit.end, checkNotNull(worstOf(left, unit)), evidence)
            } else {
                state.candidate(start, unit.end, context.algebra.perUnit(value, divisor.expression), evidence)
            }
        }

    private fun continuations(level: Level, index: Int): List<Continuation> {
        val signs = signsOf(level).mapNotNull { operator ->
            state.operatorEnd(index, operator)?.let { end ->
                val minus = end.takeIf { tokens.isSymbol(index, "-") }
                Continuation(source.expressions(level.tighter, end), afterMinus = minus) { left, right ->
                    apply(operator, left, right)
                }
            }
        }
        return signs + parts.infix[level].orEmpty().mapNotNull { part ->
            rightsOf(part, index)?.let { rights ->
                val complete = if (part.isWhole) rights.filter { it.error == null } else rights
                val evidence = part.evidence + endings.evidenceOf(part.trigger, index)
                Continuation(complete, part.isWhole, evidence) { left, right ->
                    part.combine(
                        context,
                        left,
                        right,
                    )
                }
            }
        }
    }

    /** The values on the right side of a [part], or `null` if its word does not stand at [index]. */
    private fun rightsOf(part: InfixPart, index: Int): List<Candidate>? {
        val rights = when (val trigger = part.trigger) {
            is Trigger.Word -> state.words.roleAt(index, trigger.role)?.let { source.expressions(part.right, it.end) }

            is Trigger.Postposed ->
                trigger.sign.let { if (it == null) index else state.operatorEnd(index, it) }
                    ?.takeIf { state.words.hasRole(trigger.role) && startsNumber(it) }
                    ?.let { source.expressions(part.right, it) }
                    ?.mapNotNull { it.before(trigger.role, state.words) }

            // Two values without a word between them are only joined if both are complete.
            Trigger.Adjacent ->
                if (startsNumber(index)) source.expressions(part.right, index).filter { it.error == null } else null
        }
        return if (part.level == Level.Neighbour) rights?.filterNot { it.lacksUnit(rights) } else rights
    }

    /**
     * Whether this number is the beginning of a quantity among all [rights], so that it is not a plain one. A half
     * before the form for a conversion is none.
     */
    private fun Candidate.lacksUnit(rights: List<Candidate>): Boolean = value?.type?.kind == ValueType.Kind.Number &&
        !endings.converts(end) &&
        !(state.words.roleAt(end, inUnit) != null && value.node.isBelowOne()) &&
        rights.any { it.end > end && it.value?.type?.kind == ValueType.Kind.Quantity }

    private fun startsNumber(index: Int): Boolean = when (tokens[index]) {
        is Token.Number, is Token.VulgarFraction -> true
        is Token.Symbol -> tokens.isSymbol(index, "%") || units.unitsBeforeNumber(index).isNotEmpty()
        else -> state.words.numberWordAt(index) != null || units.unitsBeforeNumber(index).isNotEmpty()
    }

    /** `a / 2 / unit` divides from left to right, so the number does not take the unit. */
    private fun apply(operator: Operator, left: Operand, right: Operand): Outcome? = when {
        operator == Operator.Divide && !right.isGrouped && right.node.isNumberPerUnit -> null

        else -> parts.signs[operator].orEmpty().firstNotNullOfOrNull { it.combine(context, left, right) }
            ?: context.algebra.apply(operator, left, right)
    }

    /** Words after a chain of quantities. */
    private fun withPostfixes(start: Int, left: Candidate): List<Candidate> =
        parts.postfix[PostfixLevel.Neighbour].orEmpty().mapNotNull { part ->
            state.words.roleAt(left.end, part.role)?.let { word ->
                val error = left.error
                if (error != null) {
                    broken(word.end, error, left.evidence)
                } else {
                    part.apply(context, checkNotNull(left.value), tokens.span(left.end, word.end))
                        ?.let { state.candidate(start, word.end, it, left.evidence) }
                }
            }
        }
}

/** This value with a word for the [role] behind it, or `null` if there is no such word. */
private fun Candidate.before(role: WordRole, words: QueryWords): Candidate? =
    words.roleAt(end, role)?.let { Candidate(it.end, value, error, evidence) }

/** This value on the left of something that needs the evidence of a [word]. */
private fun Candidate.with(word: Evidence): Candidate {
    val conversion = if (value?.node is Convert) Evidence.of(Likelihood.AfterConversion) else Evidence.None
    return Candidate(end, value, error, evidence + word + conversion)
}

private val InfixPart.evidence: Evidence
    get() = if (isUnusual) Evidence.of(Likelihood.RateForAmount) else Evidence.None

private fun signsOf(level: Level): List<Operator> = when (level) {
    Level.Sum -> listOf(Operator.Add, Operator.Subtract)
    Level.Product -> listOf(Operator.Multiply, Operator.Divide)
    else -> emptyList()
}

private fun Algebra.apply(operator: Operator, left: Operand, right: Operand): Outcome = when (operator) {
    Operator.Add -> add(left, right)
    Operator.Subtract -> subtract(left, right)
    Operator.Multiply -> multiply(left, right)
    Operator.Divide -> divide(left, right)
    Operator.Power -> power(left, right)
}

/** The next level that binds more tightly. */
internal val Level.tighter: Level get() = Level.entries[ordinal + 1]
