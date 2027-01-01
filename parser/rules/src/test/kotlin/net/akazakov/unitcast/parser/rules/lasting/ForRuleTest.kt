package net.akazakov.unitcast.parser.rules.lasting

import net.akazakov.unitcast.parser.core.Reason
import net.akazakov.unitcast.parser.rules.InventedWorld.assertFailures
import net.akazakov.unitcast.parser.rules.InventedWorld.assertMeanings
import org.junit.jupiter.api.Test

class ForRuleTest {
    @Test
    fun `a rate for an amount is one rate`() {
        assertMeanings(
            "3 glims for 5 FRB/2 glims" to "3 glims × (5 FRB ÷ 2 glims)",
            "3 glims/zork for 5 FRB/2 glims" to "3 glims/zork × (5 FRB ÷ 2 glims)",
            "3 glims for 5 FRB/zork per 2 glims" to "3 glims × (5 FRB/zork ÷ 2 glims)",
            "3 zorks for 5 FRB per (9:00-17:00)" to "3 zorks × (5 FRB ÷ (5:00 late − 9:00 early))",
            "5 FRB/zork for 3 zorks / 2 glims" to "5 FRB/zork × 3 zorks ÷ 2 glims",
            "3 glims for 5 FRB / 2" to "3 glims ÷ 5 FRB ÷ 2",
        )
    }

    @Test
    fun `it cancels a written denominator`() {
        assertMeanings(
            "¤5/zork for 3 zorklets" to "5 FRB/zork × 3 zorklets",
            "5 blips/zork for 2 zorks" to "5 blips/zork × 2 zorks",
            "5 blips/zork for zorklet" to "5 blips/zork × 1 zorklet",
            "5 blips/zork at 6 zorklets/blip for 2 zorks" to "5 blips/zork × 6 zorklets/blip × 2 zorks",
            "5 blips/zork at 6 blips/zorklet for 2 zorks" to "5 blips/zork ÷ 6 blips/zorklet × 2 zorks",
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
            "5 for 3 zorks" to "5 for 3 zorks",
            "(6 blips/zork / 2 blips/zork) for 3 zorks" to "(6 blips/zork / 2 blips/zork) for 3 zorks",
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

    @Test
    fun `it divides if there is nothing to cancel`() {
        assertMeanings(
            "5 blips for 3 zorks" to "5 blips ÷ 3 zorks",
            "¤5/zork for 3 glims" to "5 FRB/zork ÷ 3 glims",
            "¤5 for 3" to "5 FRB ÷ 3",
        )
    }

    @Test
    fun `the reading that cancels goes before one that divides`() {
        assertMeanings(
            "¤5/dollop for 3 dax" to "5 FRB/dollop × 3 wet daxes",
            "¤5/dollop for 3 dax in drecks" to "5 FRB/dollop × 3 wet daxes → drecks",
            "¤5/dollop for 3 dax in FRB/dollop/glim" to "5 FRB/dollop ÷ 3 heavy daxes → FRB/dollop/glim",
            "¤5 for 3 dax" to "5 FRB ÷ 3 heavy daxes",
            "3 zorks at ¤5/zork for 2 zorks" to "3 zorks × 5 FRB/zork ÷ 2 zorks",
        )
    }

    @Test
    fun `a rate on the right cancels too`() {
        assertMeanings(
            "3 zorks for ¤5/zork" to "3 zorks × 5 FRB/zork",
            "¤5/zork for 3 zorks/blorp" to "5 FRB/zork × 3 zorks/blorp",
        )
    }

    @Test
    fun `the whole left side counts if the last factor does not match`() {
        assertMeanings(
            "1 zork + 3 zorklets for ¤5/zork" to "(1 zork + 3 zorklets) × 5 FRB/zork",
        )
    }

    @Test
    fun `an amount for each and how many there are make the total, in any order`() {
        assertMeanings(
            "¤3 each for 5 blips" to "5 blips × 3 FRB/blip",
            "5 blips for ¤3 each" to "5 blips × 3 FRB/blip",
            "3 glims each for 5 blips" to "5 blips × 3 glims/blip",
            "¤3 each for 5" to "5 × 3 FRB",
            "5 for ¤3 each" to "5 × 3 FRB",
            "5 blips ¤3 each daure" to "5 blips × 3 FRB/blip",
            "5 blips/zork each for 2 zorks" to "5 blips/zork × 2 zorks",
            "¤5/zork each for 2 blips" to "2 blips × 5 FRB/zork/blip",
            "2 blips for ¤5/zork each" to "2 blips × 5 FRB/zork/blip",
            "¤5 each per zork for 2 blips" to "2 blips × 5 FRB/zork/blip",
            "2 blips/zork for ¤5 each" to "2 blips/zork × 5 FRB/blip",
            "¤5/zork each for 2 blips for 3 zorks" to "2 blips × 5 FRB/zork/blip × 3 zorks",
            "¤5/zork each for 3 zorks for 2 blips" to "2 blips × ((5 FRB/zork × 3 zorks)/blip)",
            "2 blips for 3 zorks at ¤5/zork each" to "2 blips × ((3 zorks × 5 FRB/zork)/blip)",
            "¤3 for 5 blips" to "3 FRB ÷ 5 blips",
        )
    }

    @Test
    fun `a rate for what each one has is applied first`() {
        assertMeanings(
            "¤3/zork for 8 zorks each" to "3 FRB/zork × 8 zorks",
            "¤3/zork for 8 zorks each for 5 gizmos" to "5 gizmos × ((3 FRB/zork × 8 zorks)/gizmo)",
            "9 hums for 2 zorks each" to "9 hums × 2 zorks",
        )
    }

    @Test
    fun `the word for each may stand behind what is counted`() {
        assertMeanings(
            "5 gizmos each for ¤3" to "5 gizmos × 3 FRB/gizmo",
            "5 gizmos each for ¤3/zork" to "5 gizmos × 3 FRB/zork/gizmo",
            "5 gizmos each for 2 zorks" to "5 gizmos × 2 zorks/gizmo",
            "2 zorks each for 5 gizmos" to "5 gizmos × 2 zorks/gizmo",
            "5 blips each for 2 glims/zork" to "5 blips × 2 glims/zork/blip",
        )
    }
}
