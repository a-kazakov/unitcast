package net.akazakov.unitcast.parser.rules.lasting

import net.akazakov.unitcast.parser.core.Reason
import net.akazakov.unitcast.parser.rules.InventedWorld.assertFailures
import net.akazakov.unitcast.parser.rules.InventedWorld.assertMeanings
import org.junit.jupiter.api.Test

class ForRuleTest {
    @Test
    fun `it cancels a written denominator`() {
        assertMeanings(
            "¤5/zork for 3 zorklets" to "5 FRB/zork × 3 zorklets",
            "5 blips/zork for 2 zorks" to "5 blips/zork × 2 zorks",
            "¤5/blip/zork for 2 zorks" to "5 FRB/blip/zork × 2 zorks",
        )
    }

    @Test
    fun `it cancels an implied denominator`() {
        assertMeanings(
            "5 hums for 3 zorks" to "5 hums × 3 zorks",
            "2 * 5 hums for 3 zorks" to "2 × 5 hums × 3 zorks",
            "5 hums * (1 hum / 2 hums) for 3 zorks" to "5 hums × (1 hum ÷ 2 hums) × 3 zorks",
            "5 hums / (1 hum / 2 hums) for 3 zorks" to "5 hums ÷ (1 hum ÷ 2 hums) × 3 zorks",
        )
    }

    @Test
    fun `nothing to cancel`() {
        assertFailures(
            Reason.IncompatibleUnits,
            "5 blips for 3 zorks" to "5 blips for 3 zorks",
            "¤5/zork for 3 glims" to "¤5/zork for 3 glims",
            "5 hums for 3 fizzles" to "5 hums for 3 fizzles",
            "¤5/zork for 3" to "¤5/zork for 3",
            "now for 3 zorks" to "now for 3 zorks",
        )
    }

    @Test
    fun `nothing after for`() {
        assertFailures(
            Reason.Incomplete,
            "5 hums for" to "for",
        )
    }
}
