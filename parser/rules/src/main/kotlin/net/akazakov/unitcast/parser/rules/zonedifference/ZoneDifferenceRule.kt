package net.akazakov.unitcast.parser.rules.zonedifference

import net.akazakov.unitcast.parser.core.language.WordRole
import net.akazakov.unitcast.parser.core.rule.ContextRule
import net.akazakov.unitcast.parser.core.rule.LiteralMatch
import net.akazakov.unitcast.parser.core.rule.LiteralPart
import net.akazakov.unitcast.parser.core.rule.LiteralScope
import net.akazakov.unitcast.parser.core.rule.Operand
import net.akazakov.unitcast.parser.core.rule.RulePart
import net.akazakov.unitcast.parser.core.rule.ValueType
import net.akazakov.unitcast.parser.core.rule.WordMatch
import net.akazakov.unitcast.parser.core.tree.Moment
import net.akazakov.unitcast.parser.core.tree.NamedZone
import java.time.LocalTime

/**
 * How far two time zones are apart today, role `zone-difference`: `zone-difference between a and b`.
 *
 * `between`, `from` and `of` may be left out, and so may `and` or `to` between the zones. It is the time from noon in
 * one of them to noon in the other one, so it is never negative.
 */
public object ZoneDifferenceRule : ContextRule {
    private val difference = WordRole("zone-difference")
    private val openings = listOf("between", "from", "of").map(::WordRole)
    private val middles = listOf("and", "to").map(::WordRole)

    override val id: String = "zone-difference"

    override val parts: List<RulePart> = listOf(LiteralPart((openings + middles + difference).toSet(), ::read))

    private fun read(scope: LiteralScope): List<LiteralMatch> {
        val word = scope.roleAt(scope.start, difference)
        val first = word?.let { scope.zoneAt(scope.after(openings, it.end)) }
        val second = first?.let { scope.zoneAt(scope.after(middles, it.end)) }
        return if (second == null) emptyList() else listOf(scope.difference(first, second))
    }

    private fun LiteralScope.difference(first: WordMatch<NamedZone>, second: WordMatch<NamedZone>): LiteralMatch {
        val span = span(start, second.end)
        val noon = context.now.toLocalDate().atTime(LocalTime.NOON)
        val (earlier, later) = listOf(first, second).map { Moment(noon, it.value, span) }
            .sortedBy { it.dateTime.atZone(it.zone.id).toInstant() }
            .map { Operand(it, ValueType.Moment) }
        return LiteralMatch(second.end, context.algebra.subtract(later, earlier))
    }

    private fun LiteralScope.after(roles: List<WordRole>, index: Int): Int =
        roles.firstNotNullOfOrNull { roleAt(index, it) }?.end ?: index
}
