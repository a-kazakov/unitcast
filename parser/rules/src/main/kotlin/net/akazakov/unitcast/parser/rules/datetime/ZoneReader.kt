package net.akazakov.unitcast.parser.rules.datetime

import net.akazakov.unitcast.parser.core.Span
import net.akazakov.unitcast.parser.core.rule.LiteralScope
import net.akazakov.unitcast.parser.core.rule.Operand
import net.akazakov.unitcast.parser.core.rule.WordMatch
import net.akazakov.unitcast.parser.core.token.Token
import net.akazakov.unitcast.parser.core.tree.NamedZone
import java.math.BigDecimal
import java.time.ZoneId
import java.time.ZoneOffset

/** Reads names of time zones and fixed offsets. */
internal class ZoneReader(private val scope: LiteralScope) {
    /**
     * The zone at [index]; a fixed offset may follow the name of universal time. The value is `null` if there
     * is no such offset.
     */
    fun read(index: Int): WordMatch<NamedZone?>? {
        val word = scope.roleAt(index, DateTimeRule.zoneBefore)
        // An abbreviation of a place can have the letters of the word.
        val abbreviated = scope.zoneAt(index)?.takeIf { word == null || scope.token(index).isUpperCase() }
        val named = (word?.let { scope.zoneAt(it.end) } ?: abbreviated)?.let { zone ->
            WordMatch(scope.roleAt(zone.end, DateTimeRule.zoneAfter)?.end ?: zone.end, zone.value)
        }
        val offset = named?.takeIf { it.value.id.rules == universalTime.rules }?.let { readOffset(it.end) }
        return offset ?: named
    }

    /** Whether a word for the time belongs to the zone that is read from [start] to [end]. */
    fun hasWordForTime(start: Int, end: Int): Boolean = scope.roleAt(start, DateTimeRule.zoneBefore) != null ||
        (start..<end).any { scope.roleAt(it, DateTimeRule.zoneAfter)?.end == end }

    /** An offset such as `+01:30` or `+1`, without a space before it. A duration is not an offset. */
    fun readOffset(index: Int): WordMatch<NamedZone?>? {
        val sign = signs.firstOrNull { scope.isTight(index, it.first) }?.second
        val hours = scope.numberAt(index + 1, 1..2)?.takeIf { !scope.token(index + 1).spaceBefore }
        val minutes = scope.tightDigitsAt(index + 3)?.takeIf { scope.isTight(index + 2, ":") }
        val end = if (minutes == null) index + 2 else index + 4
        val isDuration = minutes == null && scope.isDurationAt(end)
        return if (sign == null || hours == null || isDuration) {
            null
        } else {
            val total = hours * SIXTY + (minutes ?: 0)
            val isPossible = (minutes ?: 0) < SIXTY && total <= MAX_HOURS * SIXTY
            val zone = if (isPossible) ZoneOffset.ofTotalSeconds(sign * total * SIXTY) else null
            WordMatch(end, zone?.let { scope.context.language.zones.nameOf(it) })
        }
    }

    /** The zone after a time in the ISO form: one letter for universal time, an offset or a name. */
    fun readIso(index: Int): WordMatch<NamedZone?>? {
        val letter = scope.roleAt(index, DateTimeRule.isoUtc)?.takeIf { !scope.token(index).spaceBefore }
        return letter?.let { WordMatch(it.end, scope.context.language.zones.nameOf(universalTime)) }
            ?: readOffset(index)
            ?: read(index)
    }

    private fun Token.isUpperCase(): Boolean = this is Token.Word && text.all(Char::isUpperCase)

    private fun LiteralScope.isDurationAt(index: Int): Boolean = unitsAt(index).any { unit ->
        unit.toLiteral { written ->
            written.takeIf { it.type.dimension == context.moments.duration }?.let { context.algebra.quantity(one, it) }
        } != null
    }

    private companion object {
        val one = Operand.number(BigDecimal.ONE, Span(0, 0))
        const val SIXTY = 60
        const val MAX_HOURS = 18
        val universalTime: ZoneId = ZoneId.of("UTC")
        val signs = listOf("+" to 1, "-" to -1)
    }
}
