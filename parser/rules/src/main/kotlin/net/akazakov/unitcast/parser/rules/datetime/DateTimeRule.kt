package net.akazakov.unitcast.parser.rules.datetime

import net.akazakov.unitcast.parser.core.Reason
import net.akazakov.unitcast.parser.core.language.WordRole
import net.akazakov.unitcast.parser.core.rule.ContextRule
import net.akazakov.unitcast.parser.core.rule.LiteralPart
import net.akazakov.unitcast.parser.core.rule.LiteralScope
import net.akazakov.unitcast.parser.core.rule.Operand
import net.akazakov.unitcast.parser.core.rule.Outcome
import net.akazakov.unitcast.parser.core.rule.PostfixLevel
import net.akazakov.unitcast.parser.core.rule.PostfixPart
import net.akazakov.unitcast.parser.core.rule.RulePart
import net.akazakov.unitcast.parser.core.rule.TargetMatch
import net.akazakov.unitcast.parser.core.rule.TargetPart
import net.akazakov.unitcast.parser.core.rule.ValueType
import net.akazakov.unitcast.parser.core.token.inUnit
import net.akazakov.unitcast.parser.core.tree.Target
import net.akazakov.unitcast.parser.core.tree.Timestamp

/**
 * Dates, times of day, moments and time zones.
 *
 * | Roles | Text |
 * |---|---|
 * | `now` | the current moment |
 * | `from-today` | the current day, or one that is so many days from it as the number of the word |
 * | `this`, `next`, `last` | before or after a day of the week: that day of the current, next or last week |
 * | `this-weekday`, `next-weekday`, `last-weekday` | the same in one phrase; the word has the number of the day |
 * | `noon`, `midnight` | a time of day |
 * | `before-noon`, `after-noon` | next to a number from 1 to 12 with or without minutes: a half of the day |
 * | `night` | the same; from six the evening, before it the morning |
 * | `oclock-before` | before a number that it makes a time |
 * | `half-past` | a time in one phrase: the full one with the number of the word, and a half |
 * | `oclock` | after a number that it makes a time, and minutes may follow; if it is also a unit, that goes first |
 * | `and-half`, `past-oclock` | after `oclock`: thirty minutes; after the number of minutes |
 * | `zone-before`, `zone-after` | between a time and a zone; after the name of a zone |
 * | `iso-separator`, `iso-utc` | the letters in `2027-01-31T10:00:00Z` |
 * | `ordinal` | directly after the number of a day in a month |
 * | `of` | between a day and its month, and before the year |
 * | `era` | after the number of a year |
 * | `of-reversed` | between a place and its time, or the question for its day |
 * | `which-weekday-today` | the day of today, in the zone next to it if there is one |
 * | `per` | after digits with a colon: they are a pace |
 * | `in-unit` | also a unit of duration, to which digits with a colon and a range of times before it are converted |
 * | `unix` | after a number, or as a target: seconds since the start of 1970 |
 *
 * The number of `oclock` and `oclock-before` says when their clock starts to count, which is at six in East Africa.
 *
 * Further forms: a month with a day, in either order, and possibly a year, numbers in the order of the locale, and a
 * day of the week. A date without a year and a day of the week alone mean the next one, today included. A date and a
 * time, in either order, are one moment. The name of a zone may follow a time, and it is a target. It may also stand
 * before a time or `now`, next to which it may also be a target, because a question repeats the word: `what time
 * there`. With `zone-after` alone it is the time that it has there now.
 *
 * Digits with a colon before a unit of duration are a quantity: `1:30` of it is one and a half.
 *
 * Without a unit they are a duration where a time of day has no meaning. Two numbers have the first two units of the
 * clock, or the last two if the first number is too large for a day or if a unit divides them, as in a pace.
 *
 * A date, a time or an offset that does not exist is an invalid number. It still covers the whole phrase, so
 * nothing after it is reported instead.
 */
public object DateTimeRule : ContextRule {
    internal val now = WordRole("now")
    internal val fromToday = WordRole("from-today")
    internal val current = WordRole("this")
    internal val next = WordRole("next")
    internal val last = WordRole("last")
    internal val noon = WordRole("noon")
    internal val midnight = WordRole("midnight")
    internal val beforeNoon = WordRole("before-noon")
    internal val afterNoon = WordRole("after-noon")
    internal val night = WordRole("night")
    internal val isoSeparator = WordRole("iso-separator")
    internal val isoUtc = WordRole("iso-utc")
    internal val of = WordRole("of")
    internal val ordinal = WordRole("ordinal")
    internal val per = WordRole("per")
    internal val lasting = WordRole("for")
    internal val at = WordRole("at")
    internal val oclock = WordRole("oclock")
    internal val oclockBefore = WordRole("oclock-before")
    internal val halfHour = WordRole("half-past")
    internal val halfPast = WordRole("and-half")
    internal val pastHour = WordRole("past-oclock")
    internal val era = WordRole("era")
    internal val zoneBefore = WordRole("zone-before")
    internal val zoneAfter = WordRole("zone-after")
    internal val ofReversed = WordRole("of-reversed")

    /** A `word` before a day of the week, or the `weekday` with it in one phrase, for a week from this one. */
    internal class Week(val offset: Long, val word: WordRole, val weekday: WordRole)

    internal val weeks = listOf(
        Week(0, current, WordRole("this-weekday")),
        Week(1, next, WordRole("next-weekday")),
        Week(-1, last, WordRole("last-weekday")),
    )
    private val unix = WordRole("unix")
    internal val whichDay = WordRole("which-weekday")
    internal val whichDayToday = WordRole("which-weekday-today")
    internal val converting = listOf(WordRole("in"), WordRole("to"), at)

    override val id: String = "date-time"

    override val parts: List<RulePart> =
        listOf(
            LiteralPart(setOf(whichDayToday, fromToday)) { listOfNotNull(TodayReader(it).read()) },
            LiteralPart(
                setOf(now, fromToday, noon, midnight, beforeNoon, afterNoon, night) +
                    setOf(oclock, oclockBefore, halfHour, halfPast, pastHour) +
                    setOf(at, isoSeparator, isoUtc, of, ordinal, per, inUnit, era, zoneBefore, zoneAfter, ofReversed) +
                    weeks.flatMap { listOf(it.word, it.weekday) },
            ) { scope -> DateTimeReader(scope).read() },
            PostfixPart(unix, PostfixLevel.Number) { _, operand, word ->
                val node = Timestamp(operand.node, operand.node.span.union(word))
                Outcome.Accepted(Operand(node, ValueType.Moment))
            },
            TargetPart(setOf(unix, now), read = ::readTargets),
        )

    private fun readTargets(scope: LiteralScope): List<TargetMatch> {
        val asked = scope.roleAt(scope.start, now)?.end
        val start = asked?.let { end -> converting.firstNotNullOfOrNull { scope.roleAt(end, it) }?.end ?: end }
        val zone = ZoneReader(scope).read(start ?: scope.start)
        val timestamp = scope.roleAt(scope.start, unix)
        return listOfNotNull(
            zone?.let { match ->
                val end = scope.roleAt(match.end, now)?.end ?: match.end
                match.value?.let { TargetMatch.Found(end, Target.Zone(it)) }
                    ?: TargetMatch.Rejected(match.end, Reason.InvalidNumber)
            },
            timestamp?.let { TargetMatch.Found(it.end, Target.Timestamp) },
        )
    }
}
