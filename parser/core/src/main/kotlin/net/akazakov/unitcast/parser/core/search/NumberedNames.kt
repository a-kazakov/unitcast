package net.akazakov.unitcast.parser.core.search

import net.akazakov.unitcast.parser.core.rule.ScopeMatch
import net.akazakov.unitcast.parser.core.rule.WrittenUnit
import net.akazakov.unitcast.parser.core.token.TokenList

/** Reads units whose name begins with a number, such as the length of a unit in a smaller one. */
internal class NumberedNames(
    private val tokens: TokenList,
    private val names: UnitNameReader,
    private val powers: UnitPowerReader,
) {
    fun at(start: Int): List<ScopeMatch<WrittenUnit>> =
        names.numberedNamesAt(start).mapNotNull { powers.power(start, it, prefixExponent = 1) }

    /**
     * The names that begin with a quotient, such as the length `146.25/12 bloops`. Such a name is one thing wherever it
     * stands: nobody divides by `12 bloops` in it.
     */
    fun quotientsAt(start: Int): List<ScopeMatch<WrittenUnit>> =
        if (tokens.isSymbol(start + 1, "/")) at(start) else emptyList()

    /** The same in the parentheses that it has after a slash. */
    fun groupedQuotientsAt(start: Int): List<ScopeMatch<WrittenUnit>> =
        quotientsAt(start + 1).filter { tokens.isSymbol(it.end, ")") }
            .map { ScopeMatch(it.end + 1, it.value, it.error, it.evidence) }
}
