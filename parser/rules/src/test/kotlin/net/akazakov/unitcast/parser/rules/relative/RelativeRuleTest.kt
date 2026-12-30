package net.akazakov.unitcast.parser.rules.relative

import net.akazakov.unitcast.parser.core.Reason
import net.akazakov.unitcast.parser.rules.InventedWorld.assertFailures
import net.akazakov.unitcast.parser.rules.InventedWorld.assertMeanings
import org.junit.jupiter.api.Test

class RelativeRuleTest {
    @Test
    fun `a duration after or from a moment`() {
        assertMeanings(
            "3 zorks after tomorrow" to "Dudeka 30, 2026 + 3 zorks",
            "3 zorks from noon" to "Dudeka 29, 2026, 12:00 late home + 3 zorks",
            "2 zorks 5 zorklets from now" to "Dudeka 29, 2026, 9:36 late home + (2 zorks + 5 zorklets)",
        )
    }

    @Test
    fun `a duration before a moment`() {
        assertMeanings(
            "3 zorks before Primo 5, 2027" to "Primo 5, 2027 − 3 zorks",
        )
    }

    @Test
    fun `a duration ago`() {
        assertMeanings(
            "3 zorks ago" to "Dudeka 29, 2026, 9:36 late home − 3 zorks",
            "2 zorks 5 zorklets ago" to "Dudeka 29, 2026, 9:36 late home − (2 zorks + 5 zorklets)",
        )
    }

    @Test
    fun `a duration ahead`() {
        assertMeanings(
            "in 3 zorks" to "Dudeka 29, 2026, 9:36 late home + 3 zorks",
            "in 2 zorks 5 zorklets" to "Dudeka 29, 2026, 9:36 late home + (2 zorks + 5 zorklets)",
        )
    }

    @Test
    fun `whole units longer than those of the clock are counted from the current day`() {
        assertMeanings(
            "in 3 zorkages" to "Dudeka 29, 2026 + 3 zorkages",
            "3 zorkages ago" to "Dudeka 29, 2026 − 3 zorkages",
            "1.5 zorkages ago" to "Dudeka 29, 2026, 9:36 late home − 1.5 zorkages",
            "3 zorkages 2 zorks ago" to "Dudeka 29, 2026, 9:36 late home − (3 zorkages + 2 zorks)",
            "3 zorkages from now" to "Dudeka 29, 2026, 9:36 late home + 3 zorkages",
        )
    }

    @Test
    fun `anything else is incompatible`() {
        assertFailures(
            Reason.IncompatibleUnits,
            "3 blips after now" to "3 blips after now",
            "3 zorks after 2 zorks" to "3 zorks after 2 zorks",
            "now before 3 zorks" to "now before 3 zorks",
            "3 blips ago" to "3 blips ago",
            "now ago" to "now ago",
            "3 ago" to "3 ago",
        )
    }

    @Test
    fun `nothing after the word`() {
        assertFailures(
            Reason.Incomplete,
            "3 zorks after" to "after",
            "3 zorks before" to "before",
            "3 zorks from" to "from",
        )
    }
}
