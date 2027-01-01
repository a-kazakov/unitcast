package net.akazakov.unitcast.parser.core.search

import net.akazakov.unitcast.parser.core.rule.Level
import net.akazakov.unitcast.parser.core.rule.LiteralScope
import net.akazakov.unitcast.parser.core.rule.PostfixLevel
import net.akazakov.unitcast.parser.core.tree.Convert

/** Reads chains of values that words, signs or nothing at all join on one level. */
internal class InfixReader(
    private val state: SearchState,
    private val units: UnitReader,
    private val conversions: ConversionReader,
    private val source: ExpressionSource,
    private val parts: RuleParts,
    private val scopeAt: (Int) -> LiteralScope,
) {
    private val tokens = state.tokens
    private val context = state.context
    private val endings = Endings(state, units, parts)
    private val continuations = ContinuationReader(state, units, source, parts, endings, scopeAt)
    private val postfixes = Postfixes(state, units, parts.postfix[PostfixLevel.Neighbour].orEmpty())
    private val ranges = HourRanges(state.words, units, context.moments.clock)

    fun chains(level: Level, start: Int): List<Candidate> {
        val first = source.expressions(level.tighter, start)
        val table = if (level == Level.Join) neighbourTable() else operandTable()
        val earlier = state.findings.earlierChain(level, start)
        val reach = state.words.reach
        val chain = when {
            earlier == null ->
                reach.chainOf(first, table) { longer(level, start, it) }.also { state.findings.add(level, start, it) }

            // No rule asks for the values at the beginning of the query, so a later search needs no failures there.
            start == 0 -> {
                val good = first.withoutFailures()
                val before = EarlierChain(good, earlier.withoutFailures, state.findings.changes, table)
                reach.chainOf(good, before) { longer(level, start, it).withoutFailures() }
            }

            else -> {
                val before = EarlierChain(first, earlier, state.findings.changes, table)
                reach.chainOf(first, before) { longer(level, start, it) }
            }
        }
        return withLateFallbacks(chain.values)
    }

    /** The values that continue the [lefts], which all end at one token. */
    private fun longer(level: Level, start: Int, lefts: List<Candidate>): List<Candidate> =
        if (isEnd(level, lefts.first().end)) {
            emptyList()
        } else {
            withLateFallbacks(lefts.flatMap { extend(level, start, it) })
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

    /** Whether nothing that follows a value up to the token [end] can be a part of this [level], whatever it is. */
    private fun isEnd(level: Level, end: Int): Boolean =
        end >= tokens.size || state.findings.ends(level).getOrPut(end) {
            val isAlone = when (level) {
                Level.Neighbour -> !postfixes.followAt(end)
                Level.Conversion -> !conversions.followAt(end) && !postfixes.questionsFollowAt(end)
                Level.Product -> !units.dividesAt(end)
                else -> true
            }
            isAlone && continuations.at(level, end).isEmpty()
        }

    private fun extend(level: Level, start: Int, left: Candidate): List<Candidate> {
        val special = when (level) {
            Level.Neighbour -> postfixes.after(start, left)
            Level.Conversion -> conversions.convert(start, left) + postfixes.afterQuestion(start, left)
            Level.Product -> dividedByUnits(start, left)
            else -> emptyList()
        }
        val (whole, others) = continuations.at(level, left.end).partition { it.isWhole }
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
}

/** This value on the left of something that needs the evidence of a [word]. */
private fun Candidate.with(word: Evidence): Candidate {
    val conversion = if (value?.node is Convert) Evidence.of(Likelihood.AfterConversion) else Evidence.None
    return Candidate(end, value, error, evidence + word + conversion)
}

/** The next level that binds more tightly. */
internal val Level.tighter: Level get() = Level.entries[ordinal + 1]
