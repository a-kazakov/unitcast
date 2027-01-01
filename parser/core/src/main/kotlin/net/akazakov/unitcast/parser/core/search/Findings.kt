package net.akazakov.unitcast.parser.core.search

import net.akazakov.unitcast.parser.core.rule.Level
import net.akazakov.unitcast.parser.core.rule.ScopeMatch
import net.akazakov.unitcast.parser.core.rule.WrittenUnit
import net.akazakov.unitcast.parser.core.token.Change
import net.akazakov.unitcast.parser.core.token.Memo
import net.akazakov.unitcast.parser.core.token.Reach
import net.akazakov.unitcast.parser.core.tree.Target

/**
 * What one search has found out at each place of the query. A search after an [earlier] one from which it differs by
 * the [changes] continues its results.
 */
internal class Findings(
    private val reach: Reach,
    private val earlier: Findings? = null,
    val changes: List<Change> = emptyList(),
) {
    private val chains = HashMap<Int, Chain>()
    private val expressions: List<Memo<List<Candidate>>> = memos(Level.entries.size) { it.expressions }
    private val continuations: List<Memo<List<Continuation>>> = memos(Level.entries.size) { it.continuations }
    private val ends: List<Memo<Boolean>> = memos(Level.entries.size) { it.ends }
    private val targets: List<Memo<List<ScopeMatch<Target>>>> = memos(TARGET_KINDS) { it.targets }
    val unitless: Memo<List<Candidate>> = memo { it.unitless }
    val units: Memo<List<ScopeMatch<WrittenUnit>>> = memo { it.units }
    val powersOfUnits: Memo<List<ScopeMatch<WrittenUnit>>> = memo { it.powersOfUnits }
    val names: Memo<List<UnitName>> = memo { it.names }
    val namesBeforeNumbers: Memo<List<UnitName>> = memo { it.namesBeforeNumbers }

    fun expressions(level: Level): Memo<List<Candidate>> = expressions[level.ordinal]

    /** What may follow a value of this [level]. */
    fun continuations(level: Level): Memo<List<Continuation>> = continuations[level.ordinal]

    /** Whether nothing can follow a value of this [level]. */
    fun ends(level: Level): Memo<Boolean> = ends[level.ordinal]

    /** The targets after a value that is a quantity or not, and with or without a word between the two. */
    fun targets(hasQuantity: Boolean, isAdjacent: Boolean): Memo<List<ScopeMatch<Target>>> =
        targets[(if (hasQuantity) 2 else 0) + (if (isAdjacent) 1 else 0)]

    /** The chain of the earlier search on this [level] from this [start]. */
    fun earlierChain(level: Level, start: Int): Chain? = earlier?.chains?.get(placeOf(level, start))

    fun add(level: Level, start: Int, chain: Chain) {
        chains[placeOf(level, start)] = chain
    }

    private fun placeOf(level: Level, start: Int): Int = start * Level.entries.size + level.ordinal

    private fun <V> memo(same: (Findings) -> Memo<V>) = Memo(reach, earlier?.let(same), changes)

    private fun <V> memos(count: Int, same: (Findings) -> List<Memo<V>>): List<Memo<V>> =
        List(count) { kind -> memo { same(it)[kind] } }
}

private const val TARGET_KINDS = 4
