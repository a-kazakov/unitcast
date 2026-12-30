package net.akazakov.unitcast.parser.rules.adjacent

import net.akazakov.unitcast.parser.core.rule.AdjacentTargetPart
import net.akazakov.unitcast.parser.core.rule.ContextRule
import net.akazakov.unitcast.parser.core.rule.RulePart

/**
 * A target without a word before it: `5 bloops blips` is `5 bloops in blips`.
 *
 * It is any target that a word can introduce, a unit, a time zone or another form of the answer. It has to end the
 * query, directly after a value that can be converted into it. The rule does not apply to anything else, or to a unit
 * that is also a word for a conversion.
 */
public object AdjacentTargetRule : ContextRule {
    override val id: String = "adjacent-target"

    override val parts: List<RulePart> = listOf(AdjacentTargetPart)
}
