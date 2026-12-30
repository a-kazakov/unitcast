package net.akazakov.unitcast.parser.rules.datetime

import net.akazakov.unitcast.parser.core.Reason
import net.akazakov.unitcast.parser.rules.InventedWorld.assertFailures
import net.akazakov.unitcast.parser.rules.InventedWorld.assertMeanings
import org.junit.jupiter.api.Test

class TimeRuleTest {
    @Test
    fun `a time alone is today`() {
        assertMeanings(
            "3:15 late" to "Dudeka 29, 2026, 3:15 late home",
            "3 late" to "Dudeka 29, 2026, 3:00 late home",
            "12 early" to "Dudeka 29, 2026, 12:00 early home",
            "12 late" to "Dudeka 29, 2026, 12:00 late home",
            "0:05" to "Dudeka 29, 2026, 12:05 early home",
            "23:59:58.5" to "Dudeka 29, 2026, 11:59:58.5 late home",
            "noon" to "Dudeka 29, 2026, 12:00 late home",
            "midnight" to "Dudeka 29, 2026, 12:00 early home",
        )
    }

    @Test
    fun `now`() {
        assertMeanings(
            "now" to "Dudeka 29, 2026, 9:36 late home",
        )
    }

    @Test
    fun `a time in a zone is on the current date there`() {
        assertMeanings(
            "3 late far away" to "Dudeka 30, 2026, 3:00 late far away",
            "noon middle+05:30" to "Dudeka 30, 2026, 12:00 late middle+05:30",
        )
    }

    @Test
    fun `a zone is a target`() {
        assertMeanings(
            "now in far away" to "Dudeka 29, 2026, 9:36 late home → far away",
            "3 late far away in home" to "Dudeka 30, 2026, 3:00 late far away → home",
            "now to middle-03:00" to "Dudeka 29, 2026, 9:36 late home → middle-03:00",
        )
    }

    @Test
    fun `timestamps`() {
        assertMeanings(
            "1700000000 unix" to "1700000000 unix",
            "-5 unix" to "−5 unix",
            "1700000000 unix in far away" to "1700000000 unix → far away",
            "now in unix" to "Dudeka 29, 2026, 9:36 late home → unix",
            "5 unix + 3 zorks" to "5 unix + 3 zorks",
        )
    }

    @Test
    fun `two times of day have a difference without a date`() {
        assertMeanings(
            "17:30 - 9:00" to "5:30 late − 9:00 early",
            "9:00 - 17:30" to "9:00 early − 5:30 late",
        )
    }

    @Test
    fun `digits with a colon before a duration are a quantity`() {
        assertMeanings(
            "1:30 zorks" to "1.5 zorks",
            "5:30 zorks/blip" to "5.5 zorks/blip",
            "1:20 zorks" to "(4 ÷ 3) zorks",
            "30:30 zorks" to "30.5 zorks",
            "1:30:36 zorks" to "1.51 zorks",
            "3 zorks + 1:30 zorks" to "3 zorks + 1.5 zorks",
        )
    }

    @Test
    fun `a time that does not exist`() {
        assertFailures(
            Reason.InvalidNumber,
            "25:00" to "25:00",
            "9:60" to "9:60",
            "13 late" to "13 late",
            "0 early" to "0 early",
            "25:00 far away" to "25:00 far away",
            "1:75 zorks" to "1:75 zorks",
            "now to middle+20:00" to "middle+20:00",
        )
    }

    @Test
    fun `a time before other units`() {
        assertFailures(
            Reason.Syntax,
            "1:30 blips" to "blips",
        )
    }
}
