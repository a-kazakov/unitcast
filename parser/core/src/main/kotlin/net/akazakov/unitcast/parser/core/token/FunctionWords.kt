package net.akazakov.unitcast.parser.core.token

/** The names of functions in one query. */
internal class FunctionWords(
    private val tokens: TokenList,
    private val usesAt: (start: Int, end: Int) -> List<WordUse>,
) {
    /** The longest name at [start] that is followed by a parenthesis. */
    fun callAt(start: Int): FunctionWord? = namesAt(start).firstOrNull { tokens.isSymbol(it.end, "(") }

    /** The longest name at [start] if it takes one argument and no parenthesis follows it. */
    fun prefixAt(start: Int): FunctionWord? = namesAt(start).firstOrNull()
        ?.takeIf { it.takes(1) && it.function.signature.arity != null && !tokens.isSymbol(it.end, "(") }

    /** The longest name at [start] of a function whose argument stands before it. */
    fun suffixAt(start: Int): FunctionWord? = tokens.ends(start).firstNotNullOfOrNull { end ->
        usesAt(start, end).firstNotNullOfOrNull { it as? WordUse.FunctionSuffix }
            ?.let { FunctionWord(end, tokens.span(start, end), it.name, index = null) }
    }?.takeUnless { tokens.isSymbol(it.end, "(") }

    private fun namesAt(start: Int): Sequence<FunctionWord> = tokens.ends(start).asSequence().mapNotNull {
        nameAt(
            start,
            it,
        )
    }

    private fun nameAt(start: Int, end: Int): FunctionWord? = usesAt(start, end).firstNotNullOfOrNull {
        it as? WordUse.Function
    }?.name?.let {
        val index = if (it.isIndexed) tokens.indexAt(end) else null
        FunctionWord(if (index == null) end else end + 1, tokens.span(start, end), it, index)
    }
}
