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
import net.akazakov.unitcast.parser.core.tree.Target
import net.akazakov.unitcast.parser.core.tree.Timestamp

/**
 * Dates, times of day, moments and time zones.
 *
 * | Roles | Text |
 * |---|---|
 * | `now` | the current moment |
 * | `today`, `tomorrow`, `yesterday` | a day relative to the current one |
 * | `this`, `next`, `last` | before a day of the week: that day of the current, next or last week |
 * | `noon`, `midnight` | a time of day |
 * | `before-noon`, `after-noon` | after an hour from 1 to 12: a half of the day |
 * | `iso-separator`, `iso-utc` | the letters in `2027-01-31T10:00:00Z` |
 * | `ordinal` | directly after the number of a day in a month |
 * | `of` | between a day and its month |
 * | `per` | after digits with a colon: they are a pace |
 * | `unix` | after a number, or as a target: seconds since the start of 1970 |
 *
 * Further forms: a month with a day, in either order, and possibly a year, numbers in the order of the locale, and a
 * day of the week. A date without a year and a day of the week alone mean the next one, today included. A date and a
 * time, in either order, are one moment. The name of a zone may follow a time, and it is a target.
 *
 * Digits with a colon before a unit of duration are a quantity: `1:30` of it is one and a half.
 *
 * Without a unit they are a duration where a time of day has no meaning. Two numbers have the first two units of the
 * clock, or the last two if the first number is not an hour of the day or if a unit divides them, as in a pace.
 *
 * A date, a time or an offset that does not exist is an invalid number. It still covers the whole phrase, so
 * nothing after it is reported instead.
 */
public object DateTimeRule : ContextRule {
    internal val now = WordRole("now")
    internal val today = WordRole("today")
    internal val tomorrow = WordRole("tomorrow")
    internal val yesterday = WordRole("yesterday")
    internal val current = WordRole("this")
    internal val next = WordRole("next")
    internal val last = WordRole("last")
    internal val noon = WordRole("noon")
    internal val midnight = WordRole("midnight")
    internal val beforeNoon = WordRole("before-noon")
    internal val afterNoon = WordRole("after-noon")
    internal val isoSeparator = WordRole("iso-separator")
    internal val isoUtc = WordRole("iso-utc")
    internal val of = WordRole("of")
    internal val ordinal = WordRole("ordinal")
    internal val per = WordRole("per")
    private val unix = WordRole("unix")

    override val id: String = "date-time"

    override val parts: List<RulePart> =
        listOf(
            LiteralPart(
                setOf(
                    now,
                    today,
                    tomorrow,
                    yesterday,
                    current,
                    next,
                    last,
                    noon,
                    midnight,
                    beforeNoon,
                    afterNoon,
                    isoSeparator,
                    isoUtc,
                    of,
                    ordinal,
                    per,
                ),
            ) { scope -> DateTimeReader(scope).read() },
            PostfixPart(unix, PostfixLevel.Number) { _, operand, word ->
                val node = Timestamp(operand.node, operand.node.span.union(word))
                Outcome.Accepted(Operand(node, ValueType.Moment))
            },
            TargetPart(setOf(unix), read = ::readTargets),
        )

    private fun readTargets(scope: LiteralScope): List<TargetMatch> {
        val zone = ZoneReader(scope).read(scope.start)
        val timestamp = scope.roleAt(scope.start, unix)
        return listOfNotNull(
            zone?.let { match ->
                match.value?.let { TargetMatch.Found(match.end, Target.Zone(it)) }
                    ?: TargetMatch.Rejected(match.end, Reason.InvalidNumber)
            },
            timestamp?.let { TargetMatch.Found(it.end, Target.Timestamp) },
        )
    }
}
