package net.akazakov.unitcast.parser.rules.notation

import net.akazakov.unitcast.parser.core.language.WordRole
import net.akazakov.unitcast.parser.core.rule.ContextRule
import net.akazakov.unitcast.parser.core.rule.LiteralMatch
import net.akazakov.unitcast.parser.core.rule.LiteralPart
import net.akazakov.unitcast.parser.core.rule.LiteralScope
import net.akazakov.unitcast.parser.core.rule.Operand
import net.akazakov.unitcast.parser.core.rule.Outcome
import net.akazakov.unitcast.parser.core.rule.RulePart
import net.akazakov.unitcast.parser.core.rule.TargetMatch
import net.akazakov.unitcast.parser.core.rule.TargetPart
import net.akazakov.unitcast.parser.core.token.Token
import net.akazakov.unitcast.parser.core.tree.Notation
import net.akazakov.unitcast.parser.core.tree.RomanNumerals
import net.akazakov.unitcast.parser.core.tree.Target

/**
 * Other ways to write a number, as targets: roles `roman` and `fraction`. Only a number without a unit can be
 * converted.
 *
 * A word of two or more capital letters that is a Roman numeral is that number: `MMXXVI`. If it is also a unit, that
 * comes first.
 */
public object NotationRule : ContextRule {
    private val notations = mapOf(WordRole("roman") to Notation.Roman, WordRole("fraction") to Notation.Fraction)

    override val id: String = "notation"

    override val parts: List<RulePart> =
        listOf(
            TargetPart(notations.keys) { scope ->
                notations.mapNotNull { (role, notation) ->
                    scope.roleAt(scope.start, role)?.let { TargetMatch.Found(it.end, Target.Written(notation)) }
                }
            },
            LiteralPart(emptySet(), isWord = { numberOf(it) != null }, read = ::readNumeral),
        )

    private fun numberOf(text: String): Int? = if (text.length > 1) RomanNumerals.numberOf(text) else null

    private fun readNumeral(scope: LiteralScope): List<LiteralMatch> {
        val number = (scope.token(scope.start) as? Token.Word)?.let { numberOf(it.text) } ?: return emptyList()
        val end = scope.start + 1
        val value = Operand.number(number.toBigDecimal(), scope.span(scope.start, end))
        return listOf(LiteralMatch(end, Outcome.Accepted(value), scope.unitNamesAt(scope.start).isNotEmpty()))
    }
}
