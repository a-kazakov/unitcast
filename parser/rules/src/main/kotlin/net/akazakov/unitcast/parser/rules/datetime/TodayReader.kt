package net.akazakov.unitcast.parser.rules.datetime

import net.akazakov.unitcast.parser.core.Reason
import net.akazakov.unitcast.parser.core.rule.LiteralMatch
import net.akazakov.unitcast.parser.core.rule.LiteralScope
import net.akazakov.unitcast.parser.core.rule.Operand
import net.akazakov.unitcast.parser.core.rule.Outcome
import net.akazakov.unitcast.parser.core.rule.ValueType
import net.akazakov.unitcast.parser.core.rule.WordMatch
import net.akazakov.unitcast.parser.core.tree.DateValue
import net.akazakov.unitcast.parser.core.tree.NamedZone
import net.akazakov.unitcast.parser.core.tree.Target

/** Reads a question for the day of today, maybe in another zone, which can have another day already or still. */
internal class TodayReader(private val scope: LiteralScope) {
    private val zones = ZoneReader(scope)

    fun read(): LiteralMatch? = readQuestionFirst() ?: readZoneFirst()

    private fun readQuestionFirst(): LiteralMatch? = questionAt(scope.start)?.let { word ->
        val end = afterNow(word.end)
        val zone = zones.read(DateTimeRule.converting.firstNotNullOfOrNull { scope.roleAt(end, it) }?.end ?: end)
        if (zone == null) today(end, scope.context.here) else today(afterNow(zone.end), zone.value)
    }

    private fun readZoneFirst(): LiteralMatch? {
        // The names of zones are only looked up if the question can follow one.
        val isPossible = scope.start == 0 && (1..MAX_ZONE_TOKENS).any { questionAfter(it) != null }
        val zone = if (isPossible) zones.read(0) else null
        return zone?.let { questionAfter(it.end) }?.let { today(afterNow(it.end), zone.value) }
    }

    /** The question is always for now, so the word for it says nothing new. */
    private fun afterNow(index: Int): Int = scope.roleAt(index, DateTimeRule.now)?.end ?: index

    private fun questionAfter(index: Int): WordMatch<Int?>? =
        questionAt(scope.roleAt(index, DateTimeRule.ofReversed)?.end ?: index)

    private fun questionAt(index: Int): WordMatch<Int?>? = scope.roleAt(index, DateTimeRule.whichDayToday)

    /** The day that it is now in the [zone], up to the token [end]. There may be no such zone. */
    private fun today(end: Int, zone: NamedZone?): LiteralMatch {
        val span = scope.span(scope.start, end)
        val date = zone?.let { scope.context.now.withZoneSameInstant(it.id).toLocalDate() }
        val day = date?.let { Operand(DateValue(it, span), ValueType.Day) }
        val outcome = day?.let { scope.context.algebra.convert(it, Target.Day, span) }
        return LiteralMatch(end, outcome ?: Outcome.Rejected(Reason.InvalidNumber))
    }
}
