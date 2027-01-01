package net.akazakov.unitcast.parser.rules.zonedifference

import net.akazakov.unitcast.parser.core.Reason
import net.akazakov.unitcast.parser.rules.InventedWorld.assertFailures
import net.akazakov.unitcast.parser.rules.InventedWorld.assertMeanings
import org.junit.jupiter.api.Test

class ZoneDifferenceRuleTest {
    private val difference = "Dudeka 29, 2026, 12:00 late home − Dudeka 29, 2026, 12:00 late far away"

    @Test
    fun `the zone in the east comes second, whatever the order is`() {
        assertMeanings(
            "zone-difference between far away and home" to difference,
            "zone-difference between home and far away" to difference,
            "zone-difference home far away" to difference,
        )
    }

    @Test
    fun `two zones are needed`() {
        assertFailures(Reason.Syntax, "zone-difference between home" to "zone")
    }
}
