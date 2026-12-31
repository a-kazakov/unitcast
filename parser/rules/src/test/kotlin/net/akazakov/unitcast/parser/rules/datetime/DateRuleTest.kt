package net.akazakov.unitcast.parser.rules.datetime

import net.akazakov.unitcast.parser.core.Reason
import net.akazakov.unitcast.parser.rules.InventedWorld.assertFailures
import net.akazakov.unitcast.parser.rules.InventedWorld.assertMeanings
import org.junit.jupiter.api.Test

class DateRuleTest {
    @Test
    fun `a month and a day`() {
        assertMeanings(
            "Primo 5, 2027" to "Primo 5, 2027",
            "Primo 5 2027" to "Primo 5, 2027",
            "primo 5" to "Primo 5, 2027",
            "Dudeka 29" to "Dudeka 29, 2026",
            "Dudeka 28" to "Dudeka 28, 2027",
            "Dua 29" to "Dua 29, 2028",
        )
    }

    @Test
    fun `digits`() {
        assertMeanings(
            "1/31/2027" to "Primo 31, 2027",
            "2027-01-31" to "Primo 31, 2027",
        )
    }

    @Test
    fun `digits with spaces are a calculation`() {
        assertMeanings(
            "1 / 31 / 2027" to "1 ÷ 31 ÷ 2027",
            "2027 - 01 - 31" to "2027 − 01 − 31",
            "2027-1-31" to "2027 − 1 − 31",
        )
    }

    @Test
    fun `relative days`() {
        assertMeanings(
            "today" to "Dudeka 29, 2026",
            "tomorrow" to "Dudeka 30, 2026",
            "yesterday" to "Dudeka 28, 2026",
        )
    }

    @Test
    fun `days of the week`() {
        assertMeanings(
            "mard" to "Dudeka 29, 2026",
            "lun" to "Primo 4, 2027",
            "this lun" to "Dudeka 28, 2026",
            "next lun" to "Primo 4, 2027",
            "last dim" to "Dudeka 27, 2026",
            "next ven" to "Primo 8, 2027",
        )
    }

    @Test
    fun `a date and a time`() {
        assertMeanings(
            "Primo 5, 2027, 3:15 late" to "Primo 5, 2027, 3:15 late home",
            "Primo 5 15:15" to "Primo 5, 2027, 3:15 late home",
            "tomorrow, noon" to "Dudeka 30, 2026, 12:00 late home",
            "Primo 5, 2027, 3:15 late far away" to "Primo 5, 2027, 3:15 late far away",
        )
    }

    @Test
    fun `the iso form`() {
        assertMeanings(
            "2027-01-31T10:00:00Z" to "Primo 31, 2027, 10:00 early middle",
            "2027-01-31T10:00" to "Primo 31, 2027, 10:00 early home",
            "2027-01-31 10:00+05:30" to "Primo 31, 2027, 10:00 early middle+05:30",
            "2027-01-31T10:00:05.25-03:00" to "Primo 31, 2027, 10:00:05 early middle-03:00",
        )
    }

    @Test
    fun `a date that does not exist covers the whole phrase`() {
        assertFailures(
            Reason.InvalidNumber,
            "Dua 30" to "Dua 30",
            "Dua 29, 2027" to "Dua 29, 2027",
            "13/1/2027" to "13/1/2027",
            "2027-02-30T10:00:00Z" to "2027-02-30T10:00:00Z",
            "2027-02-28T25:00:00+01:00" to "2027-02-28T25:00:00+01:00",
            "2027-02-28T10:00+19:00" to "2027-02-28T10:00+19:00",
            "Primo 5 at 25:00" to "25:00",
        )
    }

    @Test
    fun `arithmetic with dates`() {
        assertMeanings(
            "Primo 5 - today" to "Primo 5, 2027 − Dudeka 29, 2026",
            "today + 3 zorks" to "Dudeka 29, 2026 + 3 zorks",
            "3 zorks + today" to "Dudeka 29, 2026 + 3 zorks",
            "today - 3 zorks" to "Dudeka 29, 2026 − 3 zorks",
        )
    }

    @Test
    fun `dates are not amounts`() {
        assertFailures(
            Reason.IncompatibleUnits,
            "today + tomorrow" to "today + tomorrow",
            "today * 2" to "today * 2",
            "today + 3 blips" to "today + 3 blips",
            "3 zorks - today" to "3 zorks - today",
            "-today" to "-today",
            "today^2" to "today^2",
            "maximum(today, tomorrow)" to "maximum(today, tomorrow)",
        )
    }

    @Test
    fun `words that need another word`() {
        assertFailures(
            Reason.Syntax,
            "next" to "next",
            "Primo" to "Primo",
            "next Primo 5" to "next",
        )
    }

    @Test
    fun `a day before its month`() {
        assertMeanings(
            "5 Primo" to "Primo 5, 2027",
            "5 Primo 2028" to "Primo 5, 2028",
            "5ono of Primo" to "Primo 5, 2027",
            "5. Primo" to "Primo 5, 2027",
            "Primo 5." to "Primo 5, 2027",
            "5. Primo 2028." to "Primo 5, 2028",
            "Primo 5ono, 2028" to "Primo 5, 2028",
        )
    }

    @Test
    fun `a time before its date`() {
        assertMeanings(
            "noon tomorrow" to "Dudeka 30, 2026, 12:00 late home",
            "3:15 late far away Primo 5" to "Primo 5, 2027, 3:15 late far away",
            "15:15 mard" to "Dudeka 29, 2026, 3:15 late home",
        )
    }
}
