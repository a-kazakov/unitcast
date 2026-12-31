package net.akazakov.unitcast.parser.core.search

import net.akazakov.unitcast.parser.core.ParseError
import net.akazakov.unitcast.parser.core.Reason
import net.akazakov.unitcast.parser.core.rule.Level
import net.akazakov.unitcast.parser.core.token.ends
import net.akazakov.unitcast.parser.core.tree.Node
import java.util.BitSet

/** What the search says about a query: a tree or an error. */
internal class Verdict(
    val tree: Node?,
    val error: ParseError?,
    /** The readings that the tree uses. */
    val chosen: BitSet,
    /** The readings of every tree that is possible. */
    val alive: BitSet,
)

/** Chooses the answer among all candidates for a query. */
internal class Diagnosis(private val state: SearchState, private val search: Search) {
    private val tokens = state.tokens

    fun verdict(): Verdict {
        val (whole, partial) = search.expressions(Level.Conversion, 0)
            .filterNot { it.value?.type?.isPart == true }
            .partition { it.end >= tokens.size }
        partial.forEach { state.stopAt(it.end) }
        val best = bestOf(whole.filter { it.error == null })
        return if (best == null) {
            Verdict(tree = null, errorOf(whole), chosen = BitSet(), alive = BitSet())
        } else {
            success(best, whole)
        }
    }

    /** The cheapest one, or one that reads the words in another way and whose result is simpler by more than that. */
    private fun bestOf(whole: List<Candidate>): Candidate? {
        val cheapest = whole.minByOrNull { it.evidence.cost } ?: return null
        return whole.filter { it === cheapest || it.evidence.differsInWords(cheapest.evidence) }.minBy {
            it.evidence.cost + Evidence.costOfUnits(state.context.unitsIn(checkNotNull(it.value).type))
        }
    }

    private fun success(best: Candidate, whole: List<Candidate>): Verdict {
        val operand = state.context.moments.anchor(checkNotNull(best.value))
        val others = whole.filter { it.error == null && it !== best }
        val evidence = others.fold(best.evidence) { all, other -> all.or(other.evidence) }
        return Verdict(operand.node, error = null, best.evidence.chosen, evidence.alive)
    }

    private fun errorOf(whole: List<Candidate>): ParseError {
        val worst = whole.filter { it.error != null }.sortedBy { it.evidence.cost }.mapNotNull { it.error }
        return worst.firstOrNull { it.reason == Reason.Incomplete }
            ?: worst.firstOrNull { it.reason == Reason.InvalidNumber }
            ?: worst.firstOrNull()
            ?: errorAt(state.stuckAt)
    }

    /** Nothing reached the end of the query. The search got stuck at the token [index]. */
    private fun errorAt(index: Int): ParseError {
        val reason = when {
            search.startsValue(index) -> Reason.MissingOperator
            isOnlyPlace(index) -> Reason.UnknownWord
            else -> Reason.Syntax
        }
        return ParseError(reason, tokens[index].span)
    }

    /**
     * Whether the word at [index] has no meaning but the name of a place, which only counts where a zone can appear.
     */
    private fun isOnlyPlace(index: Int): Boolean = index < tokens.size &&
        state.tokens.ends(index).none { state.words.isKnown(index, it) } && state.words.zoneAt(index) != null
}
