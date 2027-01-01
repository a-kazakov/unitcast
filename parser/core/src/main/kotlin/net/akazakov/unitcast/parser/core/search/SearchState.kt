package net.akazakov.unitcast.parser.core.search

import net.akazakov.unitcast.parser.core.ParseError
import net.akazakov.unitcast.parser.core.Reason
import net.akazakov.unitcast.parser.core.rule.Level
import net.akazakov.unitcast.parser.core.rule.Operand
import net.akazakov.unitcast.parser.core.rule.Outcome
import net.akazakov.unitcast.parser.core.rule.RuleContext
import net.akazakov.unitcast.parser.core.token.NumberSuffixes
import net.akazakov.unitcast.parser.core.token.QueryWords
import net.akazakov.unitcast.parser.core.token.TokenList
import net.akazakov.unitcast.parser.core.token.WordUse
import net.akazakov.unitcast.parser.core.tree.Operator

/** Gives all values that start at a token and are made of constructs of a level or a tighter one. */
internal fun interface ExpressionSource {
    fun expressions(level: Level, start: Int): List<Candidate>
}

/** What all readers of one query share. */
internal class SearchState(
    val tokens: TokenList,
    val words: QueryWords,
    val suffixes: NumberSuffixes,
    val context: RuleContext,
    val findings: Findings,
) {
    val budget: Budget = Budget()

    /** The furthest token where something else would have been needed. */
    var stuckAt: Int = 0
        private set

    /** Records that nothing fits at the token [index]. */
    fun stopAt(index: Int) {
        stuckAt = maxOf(stuckAt, index)
    }

    /** The index behind the sign or the phrase for an [operator]. */
    fun operatorEnd(index: Int, operator: Operator): Int? = if (tokens.isSymbol(index, operator.sign)) {
        index + 1
    } else {
        words.find<WordUse.Operator, Unit>(index) { use -> Unit.takeIf { use.operator == operator } }?.end
    }

    /** Something has to follow the last token. */
    val incomplete: ParseError get() = failure(Reason.Incomplete, tokens.size, tokens.size)

    /** A value that has to follow, but the text has ended. */
    fun hole(): Candidate = broken(tokens.size, incomplete, Evidence.None)

    /** The candidate for the text from [start] to [end] with the result of an operation. */
    fun candidate(start: Int, end: Int, outcome: Outcome, evidence: Evidence): Candidate = when (outcome) {
        is Outcome.Accepted -> {
            val node = outcome.operand.node
            budget.check(node.weight <= Limits.WEIGHT && node.height <= Limits.HEIGHT)
            good(end, outcome.operand, evidence)
        }

        is Outcome.Rejected -> broken(end, failure(outcome.reason, start, end), evidence)
    }

    /**
     * Combines two parts of the text that starts at [start]. If one of them is broken, so is the result.
     * `null` if [operation] has nothing to say about the parts.
     */
    fun combine(start: Int, left: Candidate, right: Candidate, operation: (Operand, Operand) -> Outcome?): Candidate? {
        val evidence = left.evidence + right.evidence
        val (first, last) = left.value to right.value
        return if (first == null || last == null) {
            broken(right.end, checkNotNull(worstOf(left, right)), evidence)
        } else {
            operation(first, last)?.let { candidate(start, right.end, it, evidence) }
        }
    }

    /** The opposite of the value that follows the sign at [start]. */
    fun negated(start: Int, candidate: Candidate): Candidate {
        val value = candidate.value ?: return candidate
        val outcome = context.algebra.negate(value, tokens[start].span)
        return candidate(start, candidate.end, outcome, candidate.evidence)
    }

    /** Something is missing after the last token; every other failure concerns the whole construct. */
    fun failure(reason: Reason, start: Int, end: Int): ParseError = ParseError(
        reason,
        if (reason == Reason.Incomplete) tokens.span(tokens.size - 1, tokens.size) else tokens.span(start, end),
    )
}

private val Operator.sign: String
    get() = when (this) {
        Operator.Add -> "+"
        Operator.Subtract -> "-"
        Operator.Multiply -> "*"
        Operator.Divide -> "/"
        Operator.Power -> "^"
    }
