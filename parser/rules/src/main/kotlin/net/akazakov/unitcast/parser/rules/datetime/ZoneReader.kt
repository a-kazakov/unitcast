package net.akazakov.unitcast.parser.rules.datetime

import net.akazakov.unitcast.parser.core.rule.LiteralScope
import net.akazakov.unitcast.parser.core.rule.WordMatch
import net.akazakov.unitcast.parser.core.tree.NamedZone
import java.time.ZoneId
import java.time.ZoneOffset

/** Reads names of time zones and fixed offsets. */
internal class ZoneReader(private val scope: LiteralScope) {
    /**
     * The zone at [index]; a fixed offset may follow the name of universal time. The value is `null` if there
     * is no such offset.
     */
    fun read(index: Int): WordMatch<NamedZone?>? {
        val named = scope.zoneAt(index)
        val offset = named?.takeIf { it.value.id == universalTime }?.let { readOffset(it.end) }
        return offset ?: named
    }

    /** An offset such as `+01:30`, without a space before it. */
    fun readOffset(index: Int): WordMatch<NamedZone?>? {
        val sign = signs.firstOrNull { scope.isTight(index, it.first) }?.second
        val hours = scope.tightDigitsAt(index + 1)
        val minutes = scope.tightDigitsAt(index + 3)?.takeIf { scope.isTight(index + 2, ":") }
        return if (sign == null || hours == null || minutes == null) {
            null
        } else {
            val isPossible = minutes < SIXTY && hours * SIXTY + minutes <= MAX_HOURS * SIXTY
            val zone = if (isPossible) ZoneOffset.ofHoursMinutes(sign * hours, sign * minutes) else null
            WordMatch(index + 4, zone?.let { scope.context.language.zones.nameOf(it) })
        }
    }

    /** The zone after a time in the ISO form: one letter for universal time, an offset or a name. */
    fun readIso(index: Int): WordMatch<NamedZone?>? {
        val letter = scope.roleAt(index, DateTimeRule.isoUtc)?.takeIf { !scope.token(index).spaceBefore }
        return letter?.let { WordMatch(it.end, scope.context.language.zones.nameOf(universalTime)) }
            ?: readOffset(index)
            ?: read(index)
    }

    private companion object {
        const val SIXTY = 60
        const val MAX_HOURS = 18
        val universalTime: ZoneId = ZoneId.of("UTC")
        val signs = listOf("+" to 1, "-" to -1)
    }
}
