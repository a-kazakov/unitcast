package net.akazakov.unitcast.evaluator

import net.akazakov.unitcast.evaluator.EvaluationError.Reason
import net.akazakov.unitcast.parser.core.tree.Binary
import net.akazakov.unitcast.parser.core.tree.Convert
import net.akazakov.unitcast.parser.core.tree.DateValue
import net.akazakov.unitcast.parser.core.tree.NamedZone
import net.akazakov.unitcast.parser.core.tree.Node
import net.akazakov.unitcast.parser.core.tree.Operator
import net.akazakov.unitcast.parser.core.tree.Target
import net.akazakov.unitcast.parser.core.tree.TimeOfDay
import net.akazakov.unitcast.parser.core.tree.Timestamp
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

class MomentsTest {
    private val tokyo = NamedZone(ZoneId.of("Asia/Tokyo"), "Tokyo")

    @Test
    fun `months and years follow the calendar`() {
        assertEquals("2027-02-28", dateOf(date("2027-01-31") + quantity("1 month")))
        assertEquals("2028-02-29", dateOf(date("2028-01-31") + quantity("1 month")))
        assertEquals("2026-02-28", dateOf(date("2024-02-29") + quantity("2 year")))
        assertEquals("2027-03-31", dateOf(date("2027-01-31") + (quantity("1 month") + quantity("1 month"))))
        assertEquals("2026-11-30", dateOf(date("2026-12-31") - quantity("1 month")))
        assertEquals("2027-03-31", dateOf(date("2027-01-31") + number("2") * quantity("1 month")))
    }

    @Test
    fun `days keep the time on the clock and hours do not`() {
        val beforeTheChange = moment("2027-03-13T12:00")

        assertEquals("2027-03-14T12:00", timeOf(beforeTheChange + quantity("1 day")))
        assertEquals("2027-03-14T13:00", timeOf(beforeTheChange + quantity("24 hour")))
        assertEquals("2027-03-14T00:00", timeOf(beforeTheChange + quantity("0.5 day")))
        assertEquals("2027-06-16T00:00", timeOf(date("2027-06-01") + quantity("0.5 month")))
    }

    @Test
    fun `a time that the clocks skip moves on, and the first of two counts`() {
        assertEquals("2027-03-14T03:30", timeOf(moment("2027-03-14T02:30")))
        assertEquals("2027-11-07T01:30-07:00", point(moment("2027-11-07T01:30")).at.toOffsetDateTime().toString())
    }

    @Test
    fun `a day stays a day until a time is added`() {
        assertTrue(point(date("2027-01-31") + quantity("1 week")).isDay)
        assertFalse(point(date("2027-01-31") + quantity("1 hour")).isDay)
        assertFalse(point(moment("2027-01-31T00:00") + quantity("1 day")).isDay)
    }

    @Test
    fun `the result says how the query writes the moment, if it does not calculate it`() {
        val noon = moment("2027-01-31T12:00")
        assertEquals(Target.Zone(point(noon).zone), point(noon).writtenAs)
        assertEquals(Target.Zone(point(noon).zone), point(date("2027-01-31")).writtenAs)
        assertEquals(Target.Timestamp, point(Timestamp(number("0"), nowhere)).writtenAs)
        assertEquals(null, point(noon + quantity("1 hour")).writtenAs)
        assertEquals(null, point(Timestamp(number("6") * number("10"), nowhere)).writtenAs)
        // The clocks skip it and show 3:30.
        assertEquals(null, point(moment("2027-03-14T02:30")).writtenAs)
    }

    @Test
    fun `two days differ by days on the calendar, moments by elapsed time`() {
        assertSame(quantity("31 day"), date("2027-04-01") - date("2027-03-01"))
        assertEquals("day", sourceOf(date("2027-04-01") - date("2027-03-01")))
        assertSame(quantity("743 hour"), moment("2027-04-01T00:00") - date("2027-03-01"))
        assertEquals("hour", sourceOf(moment("2027-04-01T00:00") - date("2027-03-01")))
        assertSame(quantity("-17 hour"), moment("2027-04-01T00:00", tokyo) - moment("2027-04-01T01:00"))
    }

    @Test
    fun `two times of day differ on the clock`() {
        val difference = Binary(Operator.Subtract, time("06:00"), time("22:00"), nowhere)

        assertSame(quantity("-16 hour"), difference)
        assertEquals("2027-01-01T08:00", timeOf(date("2027-01-02") + difference))
    }

    @Test
    fun `a day is the one in its zone, and a date is the same everywhere`() {
        val noon = moment("2027-01-01T12:00")
        val there = point(Convert(noon, Target.Day(tokyo), nowhere))

        assertEquals("2027-01-02T00:00+09:00", there.at.toOffsetDateTime().toString())
        assertEquals(listOf(true, "Tokyo"), listOf(there.isDay, there.zone.name))
        assertEquals("2027-01-01T00:00", timeOf(Convert(noon, Target.Day(), nowhere)))
        assertEquals("2027-01-01T00:00", timeOf(Convert(date("2027-01-01"), Target.Day(tokyo), nowhere)))
    }

    @Test
    fun `a zone changes the clock and unix changes nothing`() {
        val noon = moment("2027-01-01T12:00")
        val there = point(Convert(noon, Target.Zone(tokyo), nowhere))
        val unix = point(Convert(noon, Target.Timestamp, nowhere))

        assertEquals("2027-01-02T05:00+09:00", there.at.toOffsetDateTime().toString())
        assertEquals("Tokyo", there.zone.name)
        assertEquals(point(noon).at, unix.at)
        assertEquals(Target.Timestamp, unix.target)
        assertEquals("2023-11-14T14:13:20", timeOf(Timestamp(number("1700000000"), nowhere)))
        assertEquals("1969-12-31T15:59:59", timeOf(Timestamp(number("-0.5"), nowhere)))
    }

    @Test
    fun `the calendar has four digits for the year`() {
        listOf(
            date("2027-01-01") + quantity("8000 year"),
            date("2027-01-01") - quantity("2027 year"),
            date("2027-01-01") + quantity("1e30 day"),
            date("2027-01-01") + quantity("1e12 day"),
            Timestamp(number("1e15"), nowhere),
            Timestamp(number("1e30"), nowhere),
        ).forEach { assertEquals(Reason.OutOfDomain, reason(it), it.toString()) }
    }

    private fun date(text: String): Node = DateValue(LocalDate.parse(text), nowhere)

    private fun time(text: String): Node = TimeOfDay(LocalTime.parse(text), null, nowhere)

    private fun dateOf(tree: Node): String = point(tree).at.toLocalDate().toString()

    private fun timeOf(tree: Node): String = point(tree).at.toLocalDateTime().toString()
}
