package net.akazakov.unitcast.parser.rules.datetime

import net.akazakov.unitcast.parser.core.Reason
import net.akazakov.unitcast.parser.core.rule.LiteralMatch
import net.akazakov.unitcast.parser.core.rule.LiteralScope
import net.akazakov.unitcast.parser.core.rule.Operand
import net.akazakov.unitcast.parser.core.rule.Outcome
import net.akazakov.unitcast.parser.core.rule.ValueType
import net.akazakov.unitcast.parser.core.token.Token
import net.akazakov.unitcast.parser.core.tree.Moment
import net.akazakov.unitcast.parser.core.tree.NamedZone
import net.akazakov.unitcast.parser.core.tree.Target
import net.akazakov.unitcast.parser.core.tree.TimeOfDay

/** Reads a zone at the beginning of the query, and then a time there or the word for now. */
internal class ZoneFirstReader(private val scope: LiteralScope) {
    private val clocks = ClockReader(scope)

    fun read(): LiteralMatch? {
        val isPossible = scope.start == 0 && scope.token(0) is Token.Word
        // The names of zones are only looked up if something can follow one.
        val ends = if (isPossible) (1..MAX_ZONE_TOKENS).filter(::isAfterZone) else emptyList()
        val zone = if (ends.isEmpty()) null else scope.zoneAt(0)?.takeIf { it.end in ends }
        return zone?.let {
            val index = afterOf(it.end)
            readTimeIn(it.value, index) ?: readNowIn(it.value, index)
        }
    }

    private fun afterOf(index: Int): Int = scope.roleAt(index, DateTimeRule.ofReversed)?.end ?: index

    private fun isAfterZone(index: Int): Boolean {
        val next = afterOf(index)
        val words = listOf(DateTimeRule.now, DateTimeRule.zoneAfter)
        return words.any { scope.roleAt(next, it) != null } || clocks.read(next) != null
    }

    private fun readNowIn(zone: NamedZone, index: Int): LiteralMatch? {
        val alone = scope.roleAt(index, DateTimeRule.zoneAfter)?.takeIf { scope.token(it.end) is Token.End }
        val end = (scope.roleAt(index, DateTimeRule.now) ?: alone)?.end
        return end?.let {
            val span = scope.span(0, it)
            val now = Operand(Moment(scope.context.now.toLocalDateTime(), scope.context.here, span), ValueType.Moment)
            LiteralMatch(it, scope.context.algebra.convert(now, Target.Zone(zone), span))
        }
    }

    private fun readTimeIn(zone: NamedZone, index: Int): LiteralMatch? =
        clocks.read(scope.roleAt(index, DateTimeRule.zoneAfter)?.end ?: index)?.let { clock ->
            val node = clock.time?.let { TimeOfDay(it, zone, scope.span(0, clock.end), clock.isShifted) }
            val outcome = node?.let { Outcome.Accepted(Operand(it, ValueType.TimeOfDay)) }
            LiteralMatch(clock.end, outcome ?: Outcome.Rejected(Reason.InvalidNumber))
        }

    private companion object {
        const val MAX_ZONE_TOKENS = 7
    }
}
