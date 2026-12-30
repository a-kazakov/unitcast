package net.akazakov.unitcast.parser.rules.numeralbase

import net.akazakov.unitcast.parser.core.Reason
import net.akazakov.unitcast.parser.core.language.WordRole
import net.akazakov.unitcast.parser.core.rule.ContextRule
import net.akazakov.unitcast.parser.core.rule.LiteralScope
import net.akazakov.unitcast.parser.core.rule.RulePart
import net.akazakov.unitcast.parser.core.rule.TargetMatch
import net.akazakov.unitcast.parser.core.rule.TargetPart
import net.akazakov.unitcast.parser.core.token.Token
import net.akazakov.unitcast.parser.core.tree.Target

/**
 * Number bases as targets, roles `radix` and `base`.
 *
 * `radix` is a word for one base; the language pack gives its number with the word. `base` is followed by
 * the number, from 2 to 36; any other number is invalid. Only a number without a unit can be converted.
 */
public object NumeralBaseRule : ContextRule {
    private val radix = WordRole("radix")
    private val base = WordRole("base")
    private val possible = 2..36

    override val id: String = "numeral-base"

    override val parts: List<RulePart> = listOf(TargetPart(setOf(radix, base), read = ::readTargets))

    private fun readTargets(scope: LiteralScope): List<TargetMatch> {
        val named = scope.roleAt(scope.start, radix)
        val word = scope.roleAt(scope.start, base)
        val number = word?.let { scope.token(it.end) as? Token.Number }?.takeIf { it.isPlainInteger }
        return listOfNotNull(
            named?.let { match(it.end, it.value) },
            number?.let { match(word.end + 1, it.digits.toIntOrNull()) },
        )
    }

    private fun match(end: Int, value: Int?): TargetMatch = if (value != null && value in possible) {
        TargetMatch.Found(end, Target.NumberBase(value))
    } else {
        TargetMatch.Rejected(end, Reason.InvalidNumber)
    }
}
