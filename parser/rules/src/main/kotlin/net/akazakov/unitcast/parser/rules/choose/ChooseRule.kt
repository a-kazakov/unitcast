package net.akazakov.unitcast.parser.rules.choose

import net.akazakov.unitcast.parser.core.Reason
import net.akazakov.unitcast.parser.core.language.WordRole
import net.akazakov.unitcast.parser.core.rule.ContextRule
import net.akazakov.unitcast.parser.core.rule.InfixPart
import net.akazakov.unitcast.parser.core.rule.Level
import net.akazakov.unitcast.parser.core.rule.Operand
import net.akazakov.unitcast.parser.core.rule.Outcome
import net.akazakov.unitcast.parser.core.rule.RulePart
import net.akazakov.unitcast.parser.core.rule.Trigger
import net.akazakov.unitcast.parser.core.rule.ValueType
import net.akazakov.unitcast.parser.core.tree.Call
import net.akazakov.unitcast.parser.core.tree.MathFunction

/**
 * The word `choose`, role `choose`: `n choose k` is the number of ways to choose k of n things.
 *
 * Both sides have to be numbers without a unit.
 */
public object ChooseRule : ContextRule {
    override val id: String = "choose"

    override val parts: List<RulePart> =
        listOf(
            InfixPart(Trigger.Word(WordRole("choose")), Level.Phrase, right = Level.Unary) { _, left, right ->
                if (listOf(left, right).all { it.type.kind == ValueType.Kind.Number }) {
                    val nodes = listOf(left.node, right.node)
                    val call = Call(MathFunction.Combinations, nodes, left.node.span.union(right.node.span))
                    Outcome.Accepted(Operand(call, ValueType.Number))
                } else {
                    Outcome.Rejected(Reason.IncompatibleUnits)
                }
            },
        )
}
