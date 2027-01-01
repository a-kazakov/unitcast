package net.akazakov.unitcast.parser.core.rule

import net.akazakov.unitcast.parser.core.DateOrder
import net.akazakov.unitcast.parser.core.ParseError
import net.akazakov.unitcast.parser.core.Reason
import net.akazakov.unitcast.parser.core.Span
import net.akazakov.unitcast.parser.core.language.NumberWord
import net.akazakov.unitcast.parser.core.language.WordRole
import net.akazakov.unitcast.parser.core.search.Evidence
import net.akazakov.unitcast.parser.core.search.worstOf
import net.akazakov.unitcast.parser.core.token.MAX_PHRASE_TOKENS
import net.akazakov.unitcast.parser.core.token.Token
import net.akazakov.unitcast.parser.core.tree.NamedZone
import net.akazakov.unitcast.parser.core.tree.Target

/**
 * A read-only view of the query from one position. Positions are indexes of tokens.
 *
 * The search keeps a result as long as the words that the rule has asked for keep their meaning. So a rule for the
 * beginning of the query looks at [start] before it asks for a word there.
 */
public interface LiteralScope {
    public val context: RuleContext

    /** The order of numbers in a date. */
    public val dateOrder: DateOrder

    /** The position where the phrase of the rule has to start. */
    public val start: Int

    /** The token at [index]; [Token.End] after the last one. */
    public fun token(index: Int): Token

    /** The part of the text from [from] up to, but not including, the token [end]. */
    public fun span(from: Int, end: Int): Span

    /** The longest phrase at [index] that has a [role]. */
    public fun roleAt(index: Int, role: WordRole): WordMatch<Int?>?

    /** What the core itself reads at [index], directly after a number, or `null` if it is neither of the two. */
    public fun followerAt(index: Int): Follower?

    public fun numberWordAt(index: Int): WordMatch<NumberWord>?

    /** The number of the month that the phrase at [index] names. */
    public fun monthAt(index: Int): WordMatch<Int>?

    /** The number of the day of the week that the phrase at [index] names, from 1 to 7 as in ISO 8601. */
    public fun weekdayAt(index: Int): WordMatch<Int>?

    public fun zoneAt(index: Int): WordMatch<NamedZone>?

    /** All readings of the unit that starts at [index], as long as it goes on. */
    public fun unitsAt(index: Int): List<ScopeMatch<WrittenUnit>>

    /** All readings of the one name of a unit that starts at [index], with its exponent. */
    public fun unitNamesAt(index: Int): List<ScopeMatch<WrittenUnit>>

    /** All values without a conversion that start at [index], which has to be after the start. */
    public fun expressionsAt(index: Int): List<ScopeMatch<Operand>>
}

/** Where the phrases begin that have a [role] and end directly before the start. */
public fun LiteralScope.startsBefore(role: WordRole): List<Int> =
    (maxOf(start - MAX_PHRASE_TOKENS, 0)..<start).filter { roleAt(it, role)?.end == start }

/** A phrase of the language pack up to the token [end]. */
public class WordMatch<out T>(
    public val end: Int,
    /** What belongs to the phrase; for a role the number that the language pack gives it. */
    public val value: T,
)

/**
 * A unit or a value that the core has read up to the token [end]. It can be a failed one; a rule only gets
 * the value of a good one and passes the failures on.
 */
public class ScopeMatch<out T : Any> internal constructor(
    public val end: Int,
    internal val value: T?,
    internal val error: ParseError?,
    internal val evidence: Evidence,
) {
    /** A phrase that ends with this match, unless [build] returns `null`. */
    public fun toLiteral(build: (T) -> Outcome?): LiteralMatch? {
        val outcome = when {
            isForEach -> incompatible
            value != null -> build(value)
            else -> rejection(error)
        }
        return outcome?.let { LiteralMatch(end, it, evidence, error) }
    }

    /** A phrase that contains this match and ends with the match [next], unless [build] returns `null`. */
    public fun <S : Any> toLiteral(next: ScopeMatch<S>, build: (T, S) -> Outcome?): LiteralMatch? {
        val worst = worstOf(this, next)
        val outcome = when {
            isForEach || next.isForEach -> incompatible
            value != null && next.value != null -> build(value, next.value)
            else -> rejection(worst)
        }
        return outcome?.let { LiteralMatch(next.end, it, evidence + next.evidence, worst) }
    }

    /** No phrase calculates with an amount for each one. */
    private val isForEach: Boolean get() = (value as? Operand)?.isForEach == true
}

private fun rejection(error: ParseError?): Outcome = Outcome.Rejected(error?.reason ?: Reason.Syntax)

/** A value that a rule has read up to the token [end]. */
public class LiteralMatch internal constructor(
    public val end: Int,
    public val outcome: Outcome,
    internal val evidence: Evidence,
    /** The failure of a part of the phrase. */
    internal val cause: ParseError?,
) {
    /** A match that [isLastResort] only applies if there is no other way to read the query. */
    public constructor(end: Int, outcome: Outcome, isLastResort: Boolean = false) :
        this(end, outcome, if (isLastResort) Evidence.lastResort() else Evidence.None, cause = null)

    /** The same with the words that follow, up to the token [end]. */
    public fun upTo(end: Int): LiteralMatch = LiteralMatch(end, outcome, evidence, cause)
}

/** A target that a rule has read up to the token [end]. */
public sealed interface TargetMatch {
    public val end: Int

    public class Found(override val end: Int, public val target: Target) : TargetMatch

    public class Rejected(override val end: Int, public val reason: Reason) : TargetMatch
}

/** Something after a number that is part of the arithmetic and not of a rule. */
public enum class Follower {
    /**
     * It belongs to the number and to nothing else: an exponent in any form, letters that multiply it, or a constant or
     * a function that it multiplies.
     */
    NumberPart,

    /** A sign or a word for an operation with the next value. */
    Operator,
}
