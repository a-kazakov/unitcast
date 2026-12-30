package net.akazakov.unitcast.parser.rules.unitlist

import net.akazakov.unitcast.parser.core.language.WordRole
import net.akazakov.unitcast.parser.core.rule.ContextRule
import net.akazakov.unitcast.parser.core.rule.RulePart
import net.akazakov.unitcast.parser.core.rule.UnitListPart

/**
 * Several units as one target: `5 blorps in bloops + blips`.
 *
 * Between two of them stands a plus, a comma, a colon, the word `and` (role `and`), a sign and the word, or nothing.
 * They have one dimension and a constant ratio, or else they are incompatible; without a sign or a word, such a unit is
 * no part of the target. A unit that is there twice counts once. A word for a conversion that also names a unit is one
 * of them next to a sign or a word, and otherwise only at the end of the query: `5 blorps to bloops in`.
 */
public object UnitListRule : ContextRule {
    override val id: String = "unit-list"

    override val parts: List<RulePart> = listOf(UnitListPart(WordRole("and"), signs = setOf("+", ",", ":")))
}
