package net.akazakov.unitcast.parser.rules.than

import net.akazakov.unitcast.parser.core.language.WordRole
import net.akazakov.unitcast.parser.core.rule.ContextRule
import net.akazakov.unitcast.parser.core.rule.InfixPart
import net.akazakov.unitcast.parser.core.rule.Level
import net.akazakov.unitcast.parser.core.rule.RulePart
import net.akazakov.unitcast.parser.core.rule.Trigger
import net.akazakov.unitcast.parser.core.tree.Operator

/**
 * The phrases `more than` and `less than`, roles `more-than` and `less-than`.
 *
 * `y more than x` is x + y and `y less than x` is x − y. If y is a percentage and x is not, y is that part
 * of x. The dimensions have to be equal otherwise, and moments are incompatible.
 */
public object ThanRule : ContextRule {
    override val id: String = "than"

    override val parts: List<RulePart> =
        listOf(phrase("more-than", Operator.Add), phrase("less-than", Operator.Subtract))

    private fun phrase(role: String, operator: Operator): RulePart =
        InfixPart(Trigger.Word(WordRole(role)), Level.Phrase, right = Level.Phrase) { context, left, right ->
            context.algebra.change(right, left, operator)
        }
}
