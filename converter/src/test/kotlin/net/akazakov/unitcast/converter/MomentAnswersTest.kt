package net.akazakov.unitcast.converter

import net.akazakov.unitcast.evaluator.PointInTime
import net.akazakov.unitcast.parser.core.tree.NamedZone
import net.akazakov.unitcast.parser.core.tree.Target
import net.akazakov.unitcast.units.ExchangeRates
import net.akazakov.unitcast.units.key
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

private val london = NamedZone(ZoneId.of("Europe/London"), "London")
private val pacific = NamedZone(ZoneId.of("America/Los_Angeles"), "Pacific")
private val tokyo = NamedZone(ZoneId.of("Asia/Tokyo"), "Tokyo")

/** The day is still December 29 in California. */
private val now = Instant.parse("2026-12-30T05:36:00Z")

class MomentAnswersTest {
    @Test
    fun `local time, universal time, time from now, seconds`() {
        assertEquals(
            listOf(
                "2026-12-30T00:36 Pacific",
                "2026-12-30T08:36 UTC",
                "3 hour",
                "unix 1798619760",
            ),
            answers(moment("2026-12-30T00:36", pacific)),
        )
    }

    @Test
    fun `the zone of the query comes second, and first if the query asks for it`() {
        val noon = moment("2026-12-30T12:00", tokyo)
        val asked = moment("2026-12-30T12:00", tokyo, Target.Zone(tokyo))

        assertEquals(
            listOf("2026-12-29T19:00 Pacific", "2026-12-30T12:00 Tokyo", "2026-12-30T03:00 UTC"),
            answers(noon).take(3),
        )
        assertEquals(
            listOf("2026-12-30T12:00 Tokyo", "2026-12-29T19:00 Pacific", "2026-12-30T03:00 UTC"),
            answers(asked).take(3),
        )
        assertEquals("-2.6 hour", answers(noon)[3])
    }

    @Test
    fun `clocks that show the same time appear once`() {
        assertEquals(
            listOf("2026-12-30T12:00 London", "6.4 hour", "unix 1798632000"),
            answers(moment("2026-12-30T12:00", london), here = london),
        )
        assertEquals(
            listOf("2027-07-01T12:00 London", "2027-07-01T11:00 UTC"),
            answers(moment("2027-07-01T12:00", london), here = london).take(2),
        )
    }

    @Test
    fun `seconds come first if the query asks for them`() {
        val asked = moment("2026-12-30T00:36", pacific, Target.Timestamp)

        assertEquals(listOf("unix 1798619760", "2026-12-30T00:36 Pacific"), answers(asked).take(2))
        assertEquals(4, answers(asked).size)
    }

    @Test
    fun `days are counted on the calendar`() {
        assertEquals(
            listOf("2027-01-08 Pacific", "2027-01-08T08:00 UTC", "10 day", "unix 1799395200"),
            answers(day("2027-01-08")),
        )
        assertEquals("-2 day", answers(day("2026-12-27"))[2])
        // Nothing is said about today, although the day began some hours ago.
        assertEquals(3, answers(day("2026-12-29")).size)
    }

    @Test
    fun `now has no distance from now`() {
        assertEquals(
            listOf("2026-12-29T21:36 Pacific", "2026-12-30T05:36 UTC", "unix 1798608960"),
            answers(moment("2026-12-29T21:36", pacific)),
        )
    }

    private fun moment(text: String, zone: NamedZone, target: Target? = null) =
        PointInTime(LocalDateTime.parse(text).atZone(zone.id), zone, isDay = false, target)

    private fun day(text: String) =
        PointInTime(LocalDate.parse(text).atStartOfDay(pacific.id), pacific, isDay = true, target = null)

    private fun answers(point: PointInTime, here: NamedZone = pacific): List<String> {
        val converter = Converter(ExchangeRates(LocalDate.of(2026, 12, 29), emptyMap()))
        return converter.answersTo(point, AnswerRequest(9, emptyList(), now, here)).map(::show)
    }

    private fun show(answer: Answer): String = when (answer) {
        is Answer.LocalTime -> {
            val time = answer.at.toLocalDateTime()
            "${if (answer.isDay) time.toLocalDate() else time} ${answer.zone.name}"
        }

        is Answer.FromNow -> with(answer) { "${amount.numerator.toDouble() / amount.denominator.toDouble()}" }
            .removeSuffix(".0") + " " + answer.unit.key()

        is Answer.Unix -> "unix ${answer.seconds}"

        else -> error("not an answer for a moment")
    }
}
