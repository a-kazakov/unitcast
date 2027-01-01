package net.akazakov.unitcast.parser.rules.whichday

import net.akazakov.unitcast.parser.core.language.WordRole
import net.akazakov.unitcast.parser.core.rule.ContextRule
import net.akazakov.unitcast.parser.core.rule.LiteralMatch
import net.akazakov.unitcast.parser.core.rule.LiteralPart
import net.akazakov.unitcast.parser.core.rule.LiteralScope
import net.akazakov.unitcast.parser.core.rule.Outcome
import net.akazakov.unitcast.parser.core.rule.RulePart
import net.akazakov.unitcast.parser.core.rule.TargetMatch
import net.akazakov.unitcast.parser.core.rule.TargetPart
import net.akazakov.unitcast.parser.core.tree.Convert
import net.akazakov.unitcast.parser.core.tree.Target

/**
 * The question for the day of a date, role `which-weekday`.
 *
 * `which-weekday m` and `m which-weekday` show the day of the moment m with its name in the week.
 */
public object WhichDayRule : ContextRule {
    private val whichDay = WordRole("which-weekday")

    override val id: String = "which-weekday"

    override val parts: List<RulePart> =
        listOf(
            TargetPart(setOf(whichDay)) { scope ->
                listOfNotNull(scope.roleAt(scope.start, whichDay)).map { TargetMatch.Found(it.end, Target.Day()) }
            },
            LiteralPart(setOf(whichDay), ::readMoment),
        )

    private fun readMoment(scope: LiteralScope): List<LiteralMatch> {
        val word = scope.roleAt(scope.start, whichDay) ?: return emptyList()
        return scope.expressionsAt(word.end).mapNotNull { moment ->
            moment.toLiteral {
                val isDay = (it.node as? Convert)?.target is Target.Day
                val span = scope.span(scope.start, moment.end)
                if (isDay) Outcome.Accepted(it) else scope.context.algebra.convert(it, Target.Day(), span)
            }
        }
    }
}
