package net.akazakov.unitcast.converter

import net.akazakov.unitcast.evaluator.PointInTime
import net.akazakov.unitcast.parser.core.Fraction
import net.akazakov.unitcast.parser.core.tree.NamedZone
import net.akazakov.unitcast.parser.core.tree.Target
import net.akazakov.unitcast.units.UnitData
import net.akazakov.unitcast.units.absolute
import net.akazakov.unitcast.units.compareTo
import java.math.BigDecimal
import java.time.Duration
import java.time.Instant
import java.time.ZoneOffset
import java.time.temporal.ChronoUnit

/** Universal time is the same in every language. */
private val universalTime = NamedZone(ZoneOffset.UTC, "UTC")
private val secondsPerDay = Fraction.of(86_400)

/** Units of time with their length in seconds. */
private val timeUnits = Families.time.members.map { member ->
    member.unit to UnitData.definitionOf(member.unit.factors.single().unit).scale.factor
}

/**
 * A moment in the form that the query asks for, on the clocks here, in the zone of the query, in universal time, as
 * the time from [now] and as a number of seconds. Forms that say the same thing are left out.
 */
internal fun answersToMoment(point: PointInTime, now: Instant, here: NamedZone): List<Answer> {
    val asked = if (point.target is Target.Zone) localTime(point) else null
    val zones = listOfNotNull(asked, localTimeIn(here, point), localTime(point), localTimeIn(universalTime, point))
        .distinctBy { it.at.offset }
    val unix = Answer.Unix(secondsOf(Duration.between(Instant.EPOCH, point.at.toInstant())))
    val others = listOfNotNull(fromNow(point, now, here), unix)
    return if (point.target is Target.Timestamp) listOf(unix) + zones + (others - unix) else zones + others
}

private fun localTime(point: PointInTime) = Answer.LocalTime(point.at, point.zone, point.isDay)

/** A day in this zone is a moment in the middle of a day elsewhere. */
private fun localTimeIn(zone: NamedZone, point: PointInTime): Answer.LocalTime {
    val at = point.at.withZoneSameInstant(zone.id)
    return Answer.LocalTime(at, zone, point.isDay && at.toLocalDateTime() == point.at.toLocalDateTime())
}

/** Elapsed time, or whole days on the calendar if the moment is a day; `null` if it is now. */
private fun fromNow(point: PointInTime, now: Instant, here: NamedZone): Answer.FromNow? {
    val seconds = if (point.isDay) {
        val today = now.atZone(here.id).toLocalDate()
        Fraction.of(ChronoUnit.DAYS.between(today, point.at.toLocalDate()).toInt()) * secondsPerDay
    } else {
        secondsOf(Duration.between(now, point.at.toInstant()))
    }
    val size = seconds.absolute()
    val (unit, length) = timeUnits.find { (_, length) -> size >= length && size < Families.time.limit * length }
        ?: timeUnits.first()
    return if (seconds.sign == 0) null else Answer.FromNow(seconds / length, unit)
}

private fun secondsOf(duration: Duration): Fraction =
    Fraction.of(BigDecimal.valueOf(duration.seconds) + BigDecimal.valueOf(duration.nano.toLong(), 9))
