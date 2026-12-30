package net.akazakov.unitcast.parser.rules.modulo

import net.akazakov.unitcast.parser.core.language.WordRole
import net.akazakov.unitcast.parser.core.rule.ContextRule
import net.akazakov.unitcast.parser.core.rule.InfixPart
import net.akazakov.unitcast.parser.core.rule.Level
import net.akazakov.unitcast.parser.core.rule.RulePart
import net.akazakov.unitcast.parser.core.rule.Trigger
import net.akazakov.unitcast.parser.core.tree.MathFunction

/**
 * The word `mod`, role `modulo`: `a mod b` is what is left of a after a division by b, like the function of the same
 * name. It binds like a division.
 *
 * Both sides have to be of the same dimension.
 */
public object ModuloRule : ContextRule {
    override val id: String = "modulo"

    override val parts: List<RulePart> =
        listOf(
            InfixPart(Trigger.Word(WordRole("modulo")), Level.Product, right = Level.Phrase) { context, left, right ->
                val span = left.node.span.union(right.node.span)
                context.functions.call(MathFunction.Modulo, listOf(left, right), span)
            },
        )
}
