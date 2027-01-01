package net.akazakov.unitcast.parser.rules.datetime

import net.akazakov.unitcast.parser.core.Reason
import net.akazakov.unitcast.parser.core.Span
import net.akazakov.unitcast.parser.core.rule.LiteralMatch
import net.akazakov.unitcast.parser.core.rule.LiteralScope
import net.akazakov.unitcast.parser.core.rule.Operand
import net.akazakov.unitcast.parser.core.rule.Outcome
import net.akazakov.unitcast.parser.core.rule.ValueType
import net.akazakov.unitcast.parser.core.rule.WordMatch
import net.akazakov.unitcast.parser.core.rule.startsBefore
import net.akazakov.unitcast.parser.core.token.Token
import net.akazakov.unitcast.parser.core.tree.DateValue
import net.akazakov.unitcast.parser.core.tree.Moment
import net.akazakov.unitcast.parser.core.tree.NamedZone
import net.akazakov.unitcast.parser.core.tree.Target
import java.time.ZonedDateTime

/** A day, a zone and some words for now. */
private const val MAX_PARTS = 5

/** In front of the word for the day stand a zone and a word for now at most. */
private const val MAX_TOKENS_BEFORE_DAY = 2 * MAX_ZONE_TOKENS

/**
 * Reads a question for the day of today, maybe in another zone, which can have another day already or still. A word for
 * a day next to today is such a question too if only a zone stands next to it. The zone and words for now may stand on
 * both sides. If the query asks for the time of today and not for its day, the answer is the time.
 */
internal class TodayReader(private val scope: LiteralScope) {
    private val zones = ZoneReader(scope)

    fun read(): LiteralMatch? {
        // The names of zones are only looked up if a word for the day can follow one.
        val isPossible = questionAt(scope.start) != null ||
            (scope.start == 0 && (1..MAX_TOKENS_BEFORE_DAY).any { questionAt(it) != null })
        val parts = if (isPossible) generateSequence(Said(scope.start), ::next).take(MAX_PARTS + 1) else emptySequence()
        return parts.lastOrNull()?.let(::answerTo)
    }

    /** A day so many [days] after today, and whether the words at [span] are a whole question. */
    private class AskedDay(val days: Long, val span: Span, val isQuestion: Boolean)

    /** What the query says up to the token [end]. */
    private class Said(
        val end: Int,
        val day: AskedDay? = null,
        val zone: WordMatch<NamedZone?>? = null,
        /** Whether a word for the time or for now is there. */
        val hasTime: Boolean = false,
    )

    private fun next(said: Said): Said? {
        val index = scope.roleAt(said.end, DateTimeRule.ofReversed)?.end?.takeIf { said.end > scope.start } ?: said.end
        val day = if (said.day == null) questionAt(index) else null
        val now = scope.roleAt(index, DateTimeRule.now)
        return when {
            day != null -> Said(day.end, day.value, said.zone, said.hasTime)
            now != null -> Said(now.end, said.day, said.zone, hasTime = true)
            said.zone == null -> withZone(said, index)
            else -> null
        }
    }

    private fun withZone(said: Said, index: Int): Said? {
        val start = DateTimeRule.converting.firstNotNullOfOrNull { scope.roleAt(index, it) }?.end ?: index
        return zones.read(start)?.let { zone ->
            Said(zone.end, said.day, zone, said.hasTime || zones.hasWordForTime(start, zone.end))
        }
    }

    private fun questionAt(index: Int): WordMatch<AskedDay>? {
        val question = scope.roleAt(index, DateTimeRule.whichDayToday)
        return (question ?: scope.roleAt(index, DateTimeRule.fromToday))?.let { word ->
            val days = if (question == null) checkNotNull(word.value).toLong() else 0
            WordMatch(word.end, AskedDay(days, scope.span(index, word.end), isQuestion = question != null))
        }
    }

    private fun answerTo(said: Said): LiteralMatch? {
        val asked = said.day ?: return null
        val span = scope.span(scope.start, said.end)
        val zone = said.zone?.value
        val outcome = when {
            !asked.isQuestion && !(isAlone(said.end) && (said.zone != null || said.hasTime)) -> null
            said.zone != null && zone == null -> Outcome.Rejected(Reason.InvalidNumber)
            !asked.isQuestion && said.hasTime -> if (asked.days == 0L) timeIn(zone, asked, span) else null
            else -> dayIn(zone, asked, span)
        }
        return outcome?.let { LiteralMatch(said.end, it) }
    }

    /** Whether nothing stands next to the words up to the token [end] but a question for their day. */
    private fun isAlone(end: Int): Boolean {
        val isFirst = scope.start == 0 || isSign(scope.start - 1, "(") ||
            scope.startsBefore(DateTimeRule.whichDay).isNotEmpty()
        return isFirst && (scope.token(end) is Token.End || isSign(end, ")"))
    }

    private fun isSign(index: Int, sign: String): Boolean =
        scope.token(index).let { it is Token.Symbol && it.text == sign }

    private fun timeIn(zone: NamedZone?, asked: AskedDay, span: Span): Outcome {
        val now = momentOf(scope.context.now, asked.span)
        return if (zone == null) Outcome.Accepted(now) else scope.context.algebra.convert(now, Target.Zone(zone), span)
    }

    /** The [asked] day in the [zone], or here. */
    private fun dayIn(zone: NamedZone?, asked: AskedDay, span: Span): Outcome {
        val now = scope.context.now
        val day = if (zone == null) {
            Operand(DateValue(now.toLocalDate().plusDays(asked.days), asked.span), ValueType.Day)
        } else {
            momentOf(now.withZoneSameInstant(zone.id).plusDays(asked.days), asked.span)
        }
        return scope.context.algebra.convert(day, Target.Day(zone), span)
    }

    private fun momentOf(time: ZonedDateTime, span: Span): Operand {
        val here = scope.context.here
        return Operand(Moment(time.withZoneSameInstant(here.id).toLocalDateTime(), here, span), ValueType.Moment)
    }
}
