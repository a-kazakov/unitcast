package net.akazakov.unitcast.parser.rules.into

import net.akazakov.unitcast.parser.core.language.WordRole
import net.akazakov.unitcast.parser.core.rule.ContextRule
import net.akazakov.unitcast.parser.core.rule.ConversionPart
import net.akazakov.unitcast.parser.core.rule.RulePart

/**
 * The word `into`, role `into`: converts the whole value on the left into the target on the right.
 *
 * Unlike `in` it never divides, so a value on the right side is an error.
 */
public object IntoRule : ContextRule {
    override val id: String = "into"

    override val parts: List<RulePart> = listOf(ConversionPart(WordRole("into")))
}
