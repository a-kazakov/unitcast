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
            "which-weekday-today in far away" to "Dudeka 30, 2026 → which-weekday",
            "which-weekday-today to far away" to "Dudeka 30, 2026 → which-weekday",
            "which-weekday-today far away zono" to "Dudeka 30, 2026 → which-weekday",
            "far away which-weekday-today" to "Dudeka 30, 2026 → which-weekday",
            "far away ies which-weekday-today" to "Dudeka 30, 2026 → which-weekday",
            "which-weekday-today in home" to "Dudeka 29, 2026 → which-weekday",
            "which-weekday-today now in far away" to "Dudeka 30, 2026 → which-weekday",
            "which-weekday-today in far away now" to "Dudeka 30, 2026 → which-weekday",
            "far away which-weekday-today now" to "Dudeka 30, 2026 → which-weekday",
            "which-weekday-today now" to "Dudeka 29, 2026 → which-weekday",
        )
        assertFailures(Reason.InvalidNumber, "which-weekday-today in middle+19" to "which-weekday-today in middle+19")
    }

    @Test
    fun `a day next to today is one in the zone next to it`() {
        assertMeanings(
            "today in far away" to "Dudeka 30, 2026 → which-weekday",
            "today now in far away" to "Dudeka 30, 2026 → which-weekday",
            "far away today" to "Dudeka 30, 2026 → which-weekday",
            "which-weekday today in far away" to "Dudeka 30, 2026 → which-weekday",
            "today 5 late in far away" to "Dudeka 29, 2026, 5:00 late home → far away",
            "today" to "Dudeka 29, 2026",
        )
    }

    @Test
    fun `an amount has no day`() {
        assertFailures(Reason.IncompatibleUnits, "which-weekday 3 blips" to "which-weekday 3 blips")
    }
}
