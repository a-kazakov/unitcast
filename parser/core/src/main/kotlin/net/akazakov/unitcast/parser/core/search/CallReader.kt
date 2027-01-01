package net.akazakov.unitcast.parser.core.search

import net.akazakov.unitcast.parser.core.language.WordRole
import net.akazakov.unitcast.parser.core.rule.Level
import net.akazakov.unitcast.parser.core.rule.Operand
import net.akazakov.unitcast.parser.core.rule.ScopeMatch
import net.akazakov.unitcast.parser.core.token.ARGUMENT_SEPARATOR
import net.akazakov.unitcast.parser.core.token.FunctionWord
import net.akazakov.unitcast.parser.core.token.Token
import net.akazakov.unitcast.parser.core.token.constantAt
import net.akazakov.unitcast.parser.core.tree.Operator

/** Reads calls of functions, with and without parentheses. */
internal class CallReader(
    private val state: SearchState,
    private val units: UnitReader,
    private val source: ExpressionSource,
    /** The roles of the words between the members of a list. */
    private val joins: List<WordRole>,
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
        val name = state.words.functions.callAt(start) ?: return emptyList()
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
                    tokens.isSymbol(next.end, ")") -> calls += finished(start, name, extended)
                    else -> state.stopAt(next.end)
                }
            }
        }
        return calls
    }

    /**
     * A function without parentheses, which takes the next value with its sign and its unit. If that value could also
     * be shorter, this only counts if the query has no other meaning. A unit that stands before numbers stays a unit.
     */
    fun prefixCallsAt(start: Int): List<Candidate> {
        val name = state.words.functions.prefixAt(start)
            ?.takeIf { units.unitsBeforeNumber(start).isEmpty() && rootAt(start) == null }
        return when {
            name == null -> emptyList()
            name.takesList -> listsAfter(start, name)
            else -> valuesAfter(start, name)
        }
    }

    private fun valuesAfter(start: Int, name: FunctionWord): List<Candidate> {
        val operands = state.budget.nested { source.expressions(Level.Unary, name.end) }
        val longest = operands.filter { it.error == null }.maxOfOrNull { it.end }
        return operands.map { operand ->
            val isShorter = longest != null && operand.end < longest
            val evidence = if (isShorter) operand.evidence + Evidence.lastResort() else operand.evidence
            val argument = operand.value
            if (argument == null) {
                broken(operand.end, checkNotNull(operand.error), evidence)
            } else {
                called(start, name, listOf(argument), operand.end, evidence)
            }
        }
    }

    /**
     * A function of any number of values that stand behind its name: with a separator or the word between them, or
     * nothing. It takes as many as there are.
     */
    private fun listsAfter(start: Int, name: FunctionWord): List<Candidate> {
        val lists = mutableListOf<ScopeMatch<Arguments>>()
        val open = CandidateTable<Arguments>({ it.key })
        open.add(good(name.end, Arguments(emptyList()), Evidence.None))
        open.forEachByEnd { arguments ->
            val next = if (arguments.end == name.end) name.end else nextInList(arguments.end)
            val operands = next?.let { state.budget.nested { source.expressions(Level.Unary, it) } }.orEmpty()
            for (operand in operands.filter { it.error == null }) {
                state.budget.step()
                val extended = extended(arguments, operand)
                val list = ScopeMatch(operand.end, extended.value, extended.error, extended.evidence)
                lists += list
                if (operand.end < tokens.size) open.add(list)
            }
        }
        val longest = lists.maxOfOrNull { it.end }
        return lists.filter { it.value != null && it.value.operands.size > 1 }.map { list ->
            val evidence = if (list.end == longest) list.evidence else list.evidence + Evidence.lastResort()
            called(start, name, list.value?.operands.orEmpty(), list.end, evidence)
        }
    }

    /**
     * The index of the next value behind one that ends at [end]. Without a separator between them, a sign or a word for
     * one is an operator, whatever else the word means.
     */
    private fun nextInList(end: Int): Int? {
        val separated = if (isSeparator(end)) end + 1 else end
        val next = joins.firstNotNullOfOrNull { state.words.roleAt(separated, it) }?.end ?: separated
        val isOperator = separated == end && SIGNS.any { state.operatorEnd(end, it) != null }
        return next.takeUnless { isOperator }
    }

    /**
     * The function whose sign stands at [start], if it only takes what is directly after it: `√3/2` is a half of a
     * root, although `3/2` is one number after a word.
     */
    private fun rootAt(start: Int): FunctionWord? = state.words.functions.prefixAt(start)?.takeIf { name ->
        val next = name.end
        name.isSign && (
            tokens[next] is Token.Number || state.words.constantAt(next) != null ||
                state.words.functions.callAt(next) != null || rootAt(next) != null
            )
    }

    /** The values of the sign at [start] with what is directly after it, one of the [values] there. */
    fun rootsAt(start: Int, values: (Int) -> List<Candidate>): List<Candidate> {
        val name = rootAt(start) ?: return emptyList()
        return (values(name.end) + callsAt(name.end) + rootsAt(name.end, values)).map { operand ->
            val argument = operand.value
            if (argument == null) operand else called(start, name, listOf(argument), operand.end, operand.evidence)
        }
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

    private fun finished(start: Int, function: FunctionWord, arguments: ScopeMatch<Arguments>): Candidate {
        val error = arguments.error
        return if (error != null) {
            broken(arguments.end, error, arguments.evidence)
        } else {
            called(start, function, arguments.value?.operands.orEmpty(), arguments.end, arguments.evidence)
        }
    }

    private fun called(
        start: Int,
        function: FunctionWord,
        arguments: List<Operand>,
        end: Int,
        evidence: Evidence,
    ): Candidate {
        val outcome = state.context.functions.call(function, arguments, tokens.span(start, end))
        return state.candidate(start, end, outcome, evidence)
    }

    private companion object {
        val SEPARATORS = listOf(ARGUMENT_SEPARATOR.toString(), ";")
        val SIGNS = listOf(Operator.Add, Operator.Subtract)
    }
}
