package net.akazakov.unitcast.parser.core.search

import net.akazakov.unitcast.parser.core.rule.Trigger
import net.akazakov.unitcast.parser.core.tree.Binary
import net.akazakov.unitcast.parser.core.tree.Moment
import net.akazakov.unitcast.parser.core.tree.NumberLiteral
import net.akazakov.unitcast.parser.core.tree.TimeOfDay
import net.akazakov.unitcast.parser.core.tree.lastOperand

/** Tells whether the text may go on where a value ends, so that the value is only a part of what is written. */
internal class Endings(private val state: SearchState, private val units: UnitReader, private val parts: RuleParts) {
    private val tokens = state.tokens

    /** Whether the word at [index] converts what stands before it. */
    fun converts(index: Int): Boolean = parts.conversions.any { state.words.roleAt(index, it.role) != null }

    /**
     * A word for a number that also converts rather does that: `5 zorks to blips`, if `to` may be two as well. And one
     * before a sign is rather a unit: `5 in + 3 zorks`.
     */
    fun evidenceOf(trigger: Trigger, index: Int): Evidence {
        val isUnlikely = when (trigger) {
            is Trigger.Word -> state.words.roleAt(index, trigger.role)?.end
                .let { it != null && (tokens.isSymbol(it, "+") || tokens.isSymbol(it, "-")) }

            else -> converts(index)
        }
        return if (isUnlikely) Evidence.of(Likelihood.SecondReading) else Evidence.None
    }

    /** Whether a unit after this value would be the unit of its last number, as in `6 zorks / 2 blips`. */
    fun endsWithNumber(candidate: Candidate): Boolean {
        val node = candidate.value?.node ?: return false
        val number = tokens[candidate.end - 1].span
        val last = node.lastOperand()
        // The time from one time of day to another is a difference that begins with the last one.
        val isHour = node is Binary && node.left.let { (it is TimeOfDay || it is Moment) && it.span == number }
        return isHour || (last is NumberLiteral && last.span.end == number.end)
    }

    /**
     * Whether another reading of the last words may be meant: the last number has a unit, or the last word is no unit
     * but converts the value into what follows, as one named `in` does.
     */
    fun isOpen(candidate: Candidate): Boolean {
        val end = candidate.end
        val takesConversion = converts(end - 1) && !converts(end)
        return end < tokens.size && (takesConversion || (endsWithNumber(candidate) && units.unitsAt(end).isNotEmpty()))
    }
}
