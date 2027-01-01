package net.akazakov.unitcast.parser.rules.datetime

import net.akazakov.unitcast.parser.core.Reason
import net.akazakov.unitcast.parser.core.rule.LiteralMatch
import net.akazakov.unitcast.parser.core.rule.LiteralScope
import net.akazakov.unitcast.parser.core.rule.Operand
import net.akazakov.unitcast.parser.core.rule.Outcome
import net.akazakov.unitcast.parser.core.rule.ValueType
import net.akazakov.unitcast.parser.core.rule.WordMatch
import net.akazakov.unitcast.parser.core.token.Token
import net.akazakov.unitcast.parser.core.tree.DateValue
import net.akazakov.unitcast.parser.core.tree.NamedZone
import net.akazakov.unitcast.parser.core.tree.Target

/**
 * Reads a question for the day of today, maybe in another zone, which can have another day already or still. A word for
 * a day next to today is such a question too if only a zone stands next to it.
 */
internal class TodayReader(private val scope: LiteralScope) {
    private val zones = ZoneReader(scope)

    fun read(): LiteralMatch? = readQuestionFirst() ?: readZoneFirst()

    private fun readQuestionFirst(): LiteralMatch? = questionAt(scope.start)?.let { word ->
        val end = afterNow(word.end)
        val zone = zones.read(DateTimeRule.converting.firstNotNullOfOrNull { scope.roleAt(end, it) }?.end ?: end)
        when {
            zone != null -> dayIn(zone.value, afterNow(zone.end), word.value)
            word.value.isQuestion -> dayIn(scope.context.here, end, word.value)
            else -> null
        }
    }

    private fun readZoneFirst(): LiteralMatch? {
        // The names of zones are only looked up if the question can follow one.
        val isPossible = scope.start == 0 && (1..MAX_ZONE_TOKENS).any { questionAfter(it) != null }
        val zone = if (isPossible) zones.read(0) else null
        return zone?.let { questionAfter(it.end) }?.let { dayIn(zone.value, afterNow(it.end), it.value) }
    }

    private fun isLast(index: Int): Boolean =
        scope.token(index).let { it is Token.End || (it is Token.Symbol && it.text == ")") }

    /** The question is always for now, so the word for it says nothing new. */
    private fun afterNow(index: Int): Int = scope.roleAt(index, DateTimeRule.now)?.end ?: index

    private fun questionAfter(index: Int): WordMatch<AskedDay>? =
        questionAt(scope.roleAt(index, DateTimeRule.ofReversed)?.end ?: index)

    /** A day so many [days] after today, and whether the words are a whole question. */
    private class AskedDay(val days: Int, val isQuestion: Boolean)

    private fun questionAt(index: Int): WordMatch<AskedDay>? =
        scope.roleAt(index, DateTimeRule.whichDayToday)?.let { WordMatch(it.end, AskedDay(0, isQuestion = true)) }
            ?: scope.roleAt(index, DateTimeRule.fromToday)
                ?.let { WordMatch(it.end, AskedDay(checkNotNull(it.value), isQuestion = false)) }

    /** The [asked] day in the [zone], up to the token [end]. There may be no such zone. */
    private fun dayIn(zone: NamedZone?, end: Int, asked: AskedDay): LiteralMatch? {
        if (!asked.isQuestion && !isLast(end)) return null
        val span = scope.span(scope.start, end)
        val date = zone?.let {
            scope.context.now.withZoneSameInstant(it.id).toLocalDate().plusDays(asked.days.toLong())
        }
        val day = date?.let { Operand(DateValue(it, span), ValueType.Day) }
        val outcome = day?.let { scope.context.algebra.convert(it, Target.Day, span) }
        return LiteralMatch(end, outcome ?: Outcome.Rejected(Reason.InvalidNumber))
    }
}
