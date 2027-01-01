package net.akazakov.unitcast.parser.core.search

import net.akazakov.unitcast.parser.core.rule.PostfixPart
import net.akazakov.unitcast.parser.core.token.howMany

/** Reads the words of rules that stand after a value. */
internal class Postfixes(
    private val state: SearchState,
    private val units: UnitReader,
    private val parts: List<PostfixPart>,
) {
    private val tokens = state.tokens
    private val context = state.context

    /** Whether one of the words stands at [index]. */
    fun followAt(index: Int): Boolean = parts.any { state.words.roleAt(index, it.role) != null }

    /** Whether a question for a unit stands at [index]. */
    fun questionsFollowAt(index: Int): Boolean = state.words.roleAt(index, howMany) != null

    /** The quantities on the [left] with each of the words that can stand after them. */
    fun after(start: Int, left: Candidate): List<Candidate> = parts.mapNotNull { part ->
        state.words.roleAt(left.end, part.role)?.let { word ->
            val error = left.error
            if (error != null) {
                broken(word.end, error, left.evidence)
            } else {
                // A word for each one ends the amount.
                left.value?.takeUnless { it.isForEach }
                    ?.let { part.apply(context, it, tokens.span(left.end, word.end)) }
                    ?.let { state.candidate(start, word.end, it, left.evidence) }
            }
        }
    }

    /** The whole value on the [left] with a question for a unit and then such a word, shown in this unit. */
    fun afterQuestion(start: Int, left: Candidate): List<Candidate> =
        parts.filter { it.isAfterQuestion }.flatMap { withQuestion(start, left, it) }

    private fun withQuestion(start: Int, left: Candidate, part: PostfixPart): List<Candidate> {
        val value = left.value
        val question = state.words.roleAt(left.end, howMany)
        if (value == null || question == null) return emptyList()
        return units.unitsAt(question.end).mapNotNull { unit ->
            val word = state.words.roleAt(unit.end, part.role)
            val target = unit.value?.toTarget()
            if (word == null || target == null) return@mapNotNull null
            val outcome = part.apply(context, value, tokens.span(unit.end, word.end))
                ?.then { context.algebra.convert(it, target, tokens.span(start, word.end)) }
            outcome?.let { state.candidate(start, word.end, it, left.evidence + unit.evidence) }
        }
    }
}
