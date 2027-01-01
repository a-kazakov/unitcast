package net.akazakov.unitcast.parser.rules.period

import net.akazakov.unitcast.parser.core.Reason
import net.akazakov.unitcast.parser.rules.InventedWorld.assertFailures
import net.akazakov.unitcast.parser.rules.InventedWorld.assertMeanings
import org.junit.jupiter.api.Test

class PeriodRuleTest {
    @Test
    fun `a year has a length`() {
        assertMeanings(
            "zorks in 2028" to "Primo 1, 2029 − Primo 1, 2028 → zorks",
            "kiom zorks in 2028" to "Primo 1, 2029 − Primo 1, 2028 → zorks",
            "kiom zorks in 2028 jaro" to "Primo 1, 2029 − Primo 1, 2028 → zorks",
            "2028 kiom zorks" to "Primo 1, 2029 − Primo 1, 2028 → zorks",
            "zorks in zorkage 2028" to "Primo 1, 2029 − Primo 1, 2028 → zorks",
        )
    }

    @Test
    fun `a word with the question and the unit in it asks for the length`() {
        assertMeanings(
            "2028 kiomzorke" to "Primo 1, 2029 − Primo 1, 2028 → zorks",
            "2028 jaro kiomzorke" to "Primo 1, 2029 − Primo 1, 2028 → zorks",
            "Dua 2028 kiomzorke" to "Tria 1, 2028 − Dua 1, 2028 → zorks",
            "5 zorkages kiomzorke" to "5 zorkages → zorks",
        )
    }

    @Test
    fun `a period may stand in parentheses with its unit`() {
        assertMeanings(
            "(zorks in 2028) * 2" to "(Primo 1, 2029 − Primo 1, 2028 → zorks) × 2",
            "(kiom zorks in Dua 2028)" to "Tria 1, 2028 − Dua 1, 2028 → zorks",
        )
    }

    @Test
    fun `a conversion behind it shows the length in its own unit`() {
        assertMeanings(
            "zorks in 2028 to zorkages" to "Primo 1, 2029 − Primo 1, 2028 → zorkages",
            "zorks in Dua 2028 in zorkages" to "Tria 1, 2028 − Dua 1, 2028 → zorkages",
            "2028 kiom zorks in zorkages" to "Primo 1, 2029 − Primo 1, 2028 → zorkages",
            "(zorks in 2028) in zorkages" to "Primo 1, 2029 − Primo 1, 2028 → zorks → zorkages",
        )
        assertFailures(Reason.IncompatibleUnits, "zorks in 2028 to blips" to "zorks in 2028 to blips")
    }

    @Test
    fun `a month without a year is the next one`() {
        assertMeanings(
            "zorks in Dua 2028" to "Tria 1, 2028 − Dua 1, 2028 → zorks",
            "zorks in Dua" to "Tria 1, 2027 − Dua 1, 2027 → zorks",
            "zorks in Dudeka" to "Primo 1, 2027 − Dudeka 1, 2026 → zorks",
            "zorks in Dudeka 2027" to "Primo 1, 2028 − Dudeka 1, 2027 → zorks",
        )
    }

    @Test
    fun `a number with a unit is no year`() {
        assertMeanings("zorks in 2028 zorkages" to "2028 zorkages → zorks")
    }

    @Test
    fun `only units of duration measure it`() {
        assertFailures(Reason.MissingOperator, "blips in 2028" to "2028")
    }
}
