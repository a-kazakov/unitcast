package net.akazakov.unitcast.parser.core.search

import net.akazakov.unitcast.parser.core.rule.Level
import net.akazakov.unitcast.parser.core.rule.Operand
import net.akazakov.unitcast.parser.core.rule.ScopeMatch
import net.akazakov.unitcast.parser.core.token.ARGUMENT_SEPARATOR
import net.akazakov.unitcast.parser.core.tree.MathFunction

/** Reads calls of functions. */
internal class CallReader(
    private val state: SearchState,
    private val source: ExpressionSource,
    private val functions: FunctionCalls,
) {
    private val tokens = state.tokens

    /** The arguments that have been read. */
    private class Arguments(val operands: List<Operand>) {
        /**
         * What the type of the call can depend on. Lists that agree in it are interchangeable, so their
         * number stays small however many ambiguous arguments there are.
         */
        val key: Any = run {
            val first = operands.firstOrNull()?.type
            listOf(
                operands.size,
                first,
                operands.all { it.type.dimension == first?.dimension },
                operands.all { it.type.kind == first?.kind },
            )
        }
    }

    fun callsAt(start: Int): List<Candidate> {
        val name = state.words.functionAt(start) ?: return emptyList()
        val calls = mutableListOf<Candidate>()
        val open = CandidateTable<Arguments>({ it.key })
        open.add(good(name.end + 1, Arguments(emptyList()), Evidence.None))
        open.forEachByEnd { arguments ->
            for (next in source.expressions(Level.Conversion, arguments.end)) {
                state.budget.step()
                val extended = extended(arguments, next)
                when {
                    next.end >= tokens.size -> calls += broken(tokens.size, state.incomplete, extended.evidence)
                    isSeparator(next.end) -> open.add(extended)
                    tokens.isSymbol(next.end, ")") -> calls += finished(start, name.value, extended)
                    else -> state.stopAt(next.end)
                }
            }
        }
        return calls
    }

    private fun isSeparator(index: Int): Boolean = SEPARATORS.any { tokens.isSymbol(index, it) }

    /** The arguments with one more, up to the token behind it and its separator. */
    private fun extended(arguments: ScopeMatch<Arguments>, next: Candidate): ScopeMatch<Arguments> {
        val evidence = arguments.evidence + next.evidence
        val known = arguments.value
        val operand = next.value
        return if (known == null || operand == null) {
            broken(next.end + 1, checkNotNull(worstOf(arguments, next)), evidence)
        } else {
            good(next.end + 1, Arguments(known.operands + operand), evidence)
        }
    }

    private fun finished(start: Int, function: MathFunction, arguments: ScopeMatch<Arguments>): Candidate {
        val error = arguments.error
        return if (error != null) {
            broken(arguments.end, error, arguments.evidence)
        } else {
            val operands = arguments.value?.operands.orEmpty()
            val outcome = functions.call(function, operands, tokens.span(start, arguments.end))
            state.candidate(start, arguments.end, outcome, arguments.evidence)
        }
    }

    private companion object {
        val SEPARATORS = listOf(ARGUMENT_SEPARATOR.toString(), ";")
    }
}
