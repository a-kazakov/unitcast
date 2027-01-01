package net.akazakov.unitcast.converter

import net.akazakov.unitcast.evaluator.PointInTime
import net.akazakov.unitcast.parser.core.Fraction
import net.akazakov.unitcast.parser.core.tree.NamedZone
import net.akazakov.unitcast.parser.core.tree.Target
import net.akazakov.unitcast.units.CalendarUnits
import net.akazakov.unitcast.units.UnitData
import net.akazakov.unitcast.units.absolute
import net.akazakov.unitcast.units.compareTo
import net.akazakov.unitcast.units.key
import java.math.BigDecimal
import java.time.Duration
import java.time.Instant
import java.time.ZoneOffset
import java.time.temporal.ChronoUnit

/** Universal time is the same in every language. */
private val universalTime = NamedZone(ZoneOffset.UTC, "UTC")
private val secondsPerDay = Fraction.of(86_400)

private val day = UnitData.expression(CalendarUnits.day.id)

/** Units of time, down to the second, with their length in seconds. The languages have a phrase for the first ones. */
private val timeUnits = Families.time.members.filter { it.isSingle }.map { member ->
    member.unit to UnitData.definitionOf(member.factorUnits.single()).scale.factor
}.filter { (_, length) -> length >= Fraction.One }

/**
 * A moment in the form that the query asks for, or else on the clocks here, in the zone of the query, in universal
 * time, as the time from [now] and as a number of seconds. Forms that say the same are left out, and after the first
 * answer also the form in which the query itself writes the moment. A query that is only a date asks how far it is:
 * the first answer is the number of days, which gives the same date if it is typed, and the date follows.
 */
internal fun answersToMoment(point: PointInTime, now: Instant, here: NamedZone): List<Answer> {
    val zones = listOf(localTimeIn(here, point), localTime(point), localTimeIn(universalTime, point))
        .distinctBy { it.at.offset }
    val unix = Answer.Unix(secondsOf(Duration.between(Instant.EPOCH, point.at.toInstant())))
    return when (point.target) {
        null -> {
            val distance = fromNow(point, now, here)
            if (point.isDay && point.writtenAs != null) {
                val days = Answer.FromNow(daysUntil(point, now, here), day)
                listOf(days) + zones + listOfNotNull(distance?.takeIf { it.unit.key() != day.key() }, unix)
            } else {
                val all = zones + listOfNotNull(distance, unix)
                all.take(1) + all.drop(1).filterNot { it.repeats(point) }
            }
        }

        Target.Timestamp -> listOf(unix)

        is Target.Day -> listOf(Answer.LocalTime(point.at, point.zone, isDay = true, isNamed = true))

        else -> listOf(localTime(point))
    }
}

private fun Answer.repeats(point: PointInTime): Boolean = when (point.writtenAs) {
    is Target.Zone -> this is Answer.LocalTime && at.offset == point.at.offset
    Target.Timestamp -> this is Answer.Unix
    else -> false
}

private fun localTime(point: PointInTime) = Answer.LocalTime(point.at, point.zone, point.isDay)

/** A day in this zone is a moment in the middle of a day elsewhere. */
private fun localTimeIn(zone: NamedZone, point: PointInTime): Answer.LocalTime {
    val at = point.at.withZoneSameInstant(zone.id)
    return Answer.LocalTime(at, zone, point.isDay && at.toLocalDateTime() == point.at.toLocalDateTime())
}

/** Elapsed time, or whole days on the calendar if the moment is a day; `null` if it is less than a second. */
private fun fromNow(point: PointInTime, now: Instant, here: NamedZone): Answer.FromNow? {
    val seconds = if (point.isDay) {
        daysUntil(point, now, here) * secondsPerDay
    } else {
        secondsOf(Duration.between(now, point.at.toInstant()))
    }
    val size = seconds.absolute()
    val (unit, length) = timeUnits.find { (_, length) -> size >= length }
        ?: timeUnits.first()
    return if (size < Fraction.One) null else Answer.FromNow(seconds / length, unit)
}

private fun daysUntil(point: PointInTime, now: Instant, here: NamedZone): Fraction =
    Fraction.of(ChronoUnit.DAYS.between(now.atZone(here.id).toLocalDate(), point.at.toLocalDate()).toInt())

private fun secondsOf(duration: Duration): Fraction =
    Fraction.of(BigDecimal.valueOf(duration.seconds) + BigDecimal.valueOf(duration.nano.toLong(), 9))
