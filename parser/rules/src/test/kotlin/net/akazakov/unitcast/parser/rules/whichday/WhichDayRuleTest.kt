package net.akazakov.unitcast.parser.rules.whichday

import net.akazakov.unitcast.parser.core.Reason
import net.akazakov.unitcast.parser.rules.InventedWorld.assertFailures
import net.akazakov.unitcast.parser.rules.InventedWorld.assertMeanings
import org.junit.jupiter.api.Test

class WhichDayRuleTest {
    @Test
    fun `the day of a date, with the question on either side`() {
        assertMeanings(
            "which-weekday Sepa 4 2027" to "Sepa 4, 2027 → which-weekday",
            "Sepa 4 2027 which-weekday" to "Sepa 4, 2027 → which-weekday",
            "which-weekday 3 zorkages from today" to "Dudeka 29, 2026 + 3 zorkages → which-weekday",
        )
    }

    @Test
    fun `the day of today`() {
        assertMeanings("which-weekday-today" to "Dudeka 29, 2026 → which-weekday")
    }

    @Test
    fun `the day of today in another zone is the one that it is there now`() {
        assertMeanings(
            "which-weekday-today in far away" to "Dudeka 29, 2026, 9:36 late home → far away → which-weekday",
            "which-weekday-today to far away" to "Dudeka 29, 2026, 9:36 late home → far away → which-weekday",
            "which-weekday-today far away zono" to "Dudeka 29, 2026, 9:36 late home → far away → which-weekday",
            "far away which-weekday-today" to "Dudeka 29, 2026, 9:36 late home → far away → which-weekday",
            "far away ies which-weekday-today" to "Dudeka 29, 2026, 9:36 late home → far away → which-weekday",
            "which-weekday-today in home" to "Dudeka 29, 2026, 9:36 late home → home → which-weekday",
            "which-weekday-today now in far away" to "Dudeka 29, 2026, 9:36 late home → far away → which-weekday",
            "which-weekday-today in far away now" to "Dudeka 29, 2026, 9:36 late home → far away → which-weekday",
            "far away which-weekday-today now" to "Dudeka 29, 2026, 9:36 late home → far away → which-weekday",
            "which-weekday-today now" to "Dudeka 29, 2026 → which-weekday",
        )
        assertFailures(Reason.InvalidNumber, "which-weekday-today in middle+19" to "which-weekday-today in middle+19")
    }

    @Test
    fun `a day next to today is one in the zone next to it`() {
        assertMeanings(
            "today in far away" to "Dudeka 29, 2026, 9:36 late home → far away → which-weekday",
            "tomorrow in far away" to "Dudeka 30, 2026, 9:36 late home → far away → which-weekday",
            "far away today" to "Dudeka 29, 2026, 9:36 late home → far away → which-weekday",
            "which-weekday today in far away" to "Dudeka 29, 2026, 9:36 late home → far away → which-weekday",
            "today 5 late in far away" to "Dudeka 29, 2026, 5:00 late home → far away",
            "today" to "Dudeka 29, 2026",
            "3 zorkages from today in far away" to "Dudeka 29, 2026 + 3 zorkages → far away",
        )
    }

    @Test
    fun `a word for the time next to today asks for the time and not for the day`() {
        assertMeanings(
            "today now in far away" to "Dudeka 29, 2026, 9:36 late home → far away",
            "now today in far away" to "Dudeka 29, 2026, 9:36 late home → far away",
            "now in far away today" to "Dudeka 29, 2026, 9:36 late home → far away",
            "far away zono today" to "Dudeka 29, 2026, 9:36 late home → far away",
            "far away now today" to "Dudeka 29, 2026, 9:36 late home → far away",
            "now today" to "Dudeka 29, 2026, 9:36 late home",
        )
    }

    @Test
    fun `a day and a zone belong together in any order, and a date needs no zone`() {
        assertMeanings(
            "which-weekday now in far away" to "Dudeka 29, 2026, 9:36 late home → far away → which-weekday",
            "now in far away which-weekday" to "Dudeka 29, 2026, 9:36 late home → far away → which-weekday",
            "which-weekday Primo 5 in far away" to "Primo 5, 2027 → which-weekday",
        )
    }

    @Test
    fun `an amount has no day`() {
        assertFailures(Reason.IncompatibleUnits, "which-weekday 3 blips" to "which-weekday 3 blips")
    }
}
