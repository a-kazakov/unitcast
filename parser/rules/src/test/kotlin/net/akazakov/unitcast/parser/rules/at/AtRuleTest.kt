package net.akazakov.unitcast.parser.rules.at

import net.akazakov.unitcast.parser.core.Reason
import net.akazakov.unitcast.parser.rules.InventedWorld.assertFailures
import net.akazakov.unitcast.parser.rules.InventedWorld.assertMeanings
import org.junit.jupiter.api.Test

class AtRuleTest {
    @Test
    fun `the denominator of the rate multiplies`() {
        assertMeanings(
            "3 zorks at 5 blips/zork" to "3 zorks × 5 blips/zork",
            "4 zorklets at ¤5/zork" to "4 zorklets × 5 FRB/zork",
            "6 bloops at 2 dollops/9 bloops" to "6 bloops × 2 dollops/9 bloops",
        )
    }

    @Test
    fun `the numerator of the rate divides`() {
        assertMeanings(
            "60 blips at 5 bloops/zork" to "60 blips ÷ 5 bloops/zork",
            "60 blips at 5 warble" to "60 blips ÷ 5 blips/zork",
        )
    }

    @Test
    fun `a rate that a unit implies counts too`() {
        assertMeanings(
            "3 zorks at 5 hums" to "3 zorks × 5 hums",
            "8 fizzles at 2 hums" to "8 fizzles ÷ 2 hums",
        )
    }

    @Test
    fun `all denominators together count too`() {
        assertMeanings(
            "6 blips*zorks at ¤3/blip/zork" to "6 blip×zorks × 3 FRB/blip/zork",
        )
    }

    @Test
    fun `a rate of sums stays a rate`() {
        assertMeanings(
            "3 zorks at (¤2/zork + ¤1/zorklet)" to "3 zorks × (2 FRB/zork + 1 FRB/zorklet)",
        )
    }

    @Test
    fun `it binds like a factor and to one phrase`() {
        assertMeanings(
            "1 blip + 3 zorks at 5 blips/zork" to "1 blip + 3 zorks × 5 blips/zork",
            "3 zorks at 50% of 5 blips/zork" to "3 zorks × (50% × 5 blips/zork)",
        )
    }

    @Test
    fun `both sides match`() {
        assertFailures(
            Reason.AmbiguousRate,
            "6 blips at 3 bloops/blip" to "6 blips at 3 bloops/blip",
            "¤6 at ¤3/frobling" to "¤6 at ¤3/frobling",
        )
    }

    @Test
    fun `no side matches`() {
        assertFailures(
            Reason.IncompatibleUnits,
            "6 glims at 3 blips/zork" to "6 glims at 3 blips/zork",
            "6 at 3 blips/zork" to "6 at 3 blips/zork",
            "6 blips at 3 bloops" to "6 blips at 3 bloops",
            "6 blips at 3" to "6 blips at 3",
            "now at 3 blips/zork" to "now at 3 blips/zork",
        )
    }

    @Test
    fun `a day at a time of day is a moment`() {
        assertMeanings(
            "Primo 5, 2027 at 3:15 late" to "Primo 5, 2027, 3:15 late home",
            "tomorrow at noon" to "Dudeka 30, 2026, 12:00 late home",
            "Primo 5, 2027 at 15:15 far away" to "Primo 5, 2027, 3:15 late far away",
            "tomorrow at noon + 3 zorks" to "Dudeka 30, 2026, 12:00 late home + 3 zorks",
        )
    }

    @Test
    fun `a moment has no second time of day`() {
        assertFailures(
            Reason.IncompatibleUnits,
            "now at noon" to "now at noon",
            "noon at noon" to "noon at noon",
        )
    }

    @Test
    fun `nothing after at`() {
        assertFailures(
            Reason.Incomplete,
            "3 zorks at" to "at",
            "tomorrow at" to "at",
        )
    }
}
