package net.akazakov.unitcast.parser.core.token

/** The names of functions in one query. */
internal class FunctionWords(private val tokens: TokenList, private val lexicon: Lexicon) {
    /** The longest name at [start] that is followed by a parenthesis. */
    fun callAt(start: Int): FunctionWord? = namesAt(start).firstOrNull { tokens.isSymbol(it.end, "(") }

    /** The longest name at [start] if it takes one argument and no parenthesis follows it. */
    fun prefixAt(start: Int): FunctionWord? = namesAt(start).firstOrNull()
        ?.takeIf { it.takes(1) && it.function.signature.arity != null && !tokens.isSymbol(it.end, "(") }

    /** The longest name at [start] of a function whose argument stands before it. */
    fun suffixAt(start: Int): FunctionWord? = endsAt(start).firstNotNullOfOrNull { end ->
        lexicon.usesOf(tokens.key(start, end)).firstNotNullOfOrNull { it as? WordUse.FunctionSuffix }
            ?.let { FunctionWord(end, tokens.span(start, end), it.name, index = null) }
    }?.takeUnless { tokens.isSymbol(it.end, "(") }

    private fun endsAt(start: Int) = (minOf(start + MAX_PHRASE_TOKENS, tokens.size) downTo start + 1).asSequence()

    private fun namesAt(start: Int): Sequence<FunctionWord> = endsAt(start).mapNotNull { nameAt(start, it) }

    private fun nameAt(start: Int, end: Int): FunctionWord? = lexicon.functionOf(tokens.key(start, end))?.let {
        val index = if (it.isIndexed) tokens.indexAt(end) else null
        FunctionWord(if (index == null) end else end + 1, tokens.span(start, end), it, index)
    }
}
