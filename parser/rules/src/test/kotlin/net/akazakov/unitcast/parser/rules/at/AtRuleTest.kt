package net.akazakov.unitcast.parser.rules.at

import net.akazakov.unitcast.parser.core.Reason
import net.akazakov.unitcast.parser.rules.InventedWorld.assertFailures
import net.akazakov.unitcast.parser.rules.InventedWorld.assertMeanings
import org.junit.jupiter.api.Test

class AtRuleTest {
    @Test
    fun `a rate for an amount is one rate on both sides`() {
        assertMeanings(
            "3 glims at 5 FRB per 2 glims" to "3 glims × (5 FRB ÷ 2 glims)",
            "9 FRB at 5 FRB per 2 glims" to "9 FRB ÷ (5 FRB ÷ 2 glims)",
            "9 bloops at 5:00/bloop" to "9 bloops × 5 zorklets/bloop",
            "9 FRB at 5 FRB/1 zork 3 zorklets" to "9 FRB ÷ (5 FRB ÷ (1 zork + 3 zorklets))",
            "9 FRB/zork at 5 FRB/2 glims" to "9 FRB/zork ÷ (5 FRB ÷ 2 glims)",
            "9 FRB/zork at 5 FRB / 2 zorklets" to "9 FRB/zork ÷ (5 FRB ÷ 2 zorklets)",
            "9 zorks at 5 FRB/zork / 2 in froblings" to "9 zorks × 5 FRB/zork ÷ 2 → froblings",
            "9 zorks/zorklet at 5 FRB/zork for 3 zorklets / 2 blips" to
                "9 zorks/zorklet × 5 FRB/zork × 3 zorklets ÷ 2 blips",
            "9 zorks/zorklet at 5 FRB/zork for 3 zorklets" to "9 zorks/zorklet × 5 FRB/zork × 3 zorklets",
            "9 glims/zork at 5 FRB/glim for 3 zorks" to "9 glims/zork × 5 FRB/glim × 3 zorks",
            "9 FRB/zork at 5 FRB/glim for 3 zorks / 2 blips" to "9 FRB/zork ÷ 5 FRB/glim × 3 zorks ÷ 2 blips",
            "9 FRB at 5 FRB / 12" to "9 FRB ÷ (5 FRB ÷ 12)",
            "9 FRB/zork at 5 FRB/zork per 2 glims" to "9 FRB/zork ÷ (5 FRB/zork ÷ 2 glims)",
            "9 glims at 5 FRB/zork per 2 glims" to "9 glims × (5 FRB/zork ÷ 2 glims)",
            "9 FRB at 5 FRB/glim / 2 zorks" to "9 FRB ÷ 5 FRB/glim ÷ 2 zorks",
            "9 blips at 5 blips/zork / 2" to "9 blips ÷ 5 blips/zork ÷ 2",
            "9 fizzles at 5 hums / 2" to "9 fizzles ÷ 5 hums ÷ 2",
        )
    }

    @Test
    fun `a word that also divides does not divide by a price`() {
        assertMeanings(
            "3 blips pote 5 FRB" to "3 blips × 5 FRB/blip",
            "3 blips pote 5 FRB/blip" to "3 blips × 5 FRB/blip",
            "3 blips pote 5 FRB 2 froblings" to "3 blips × ((5 FRB + 2 froblings)/blip)",
            "5 FRB pote blip" to "5 FRB/blip",
            "3 blips pote 5 zorks" to "3 blips ÷ 5 zorks",
        )
    }

    @Test
    fun `the written unit decides if both sides of the rate fit`() {
        assertMeanings(
            "6 bloops at 2 blips/bloop" to "6 bloops × 2 blips/bloop",
            "6 blips at 2 blips/bloop" to "6 blips ÷ 2 blips/bloop",
            "(6 blips + 1 bloop) at 2 blips/bloop" to "(6 blips + 1 bloop) ÷ 2 blips/bloop",
            "6 bloops at 2 blips per 3 bloops" to "6 bloops × (2 blips ÷ 3 bloops)",
            "6 blips at 2 blips / 3 bloops" to "6 blips ÷ (2 blips ÷ 3 bloops)",
        )
        assertFailures(
            Reason.IncompatibleUnits,
            "6 blorps at 2 blips/bloop" to "6 blorps at 2 blips/bloop",
            "6 blorps at 2 blips per 3 bloops" to "6 blorps at 2 blips per 3 bloops",
            "6 blorps at 2 blips/1 bloop" to "6 blorps at 2 blips/1 bloop",
        )
    }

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
    fun `if both sides match, the unit decides`() {
        assertMeanings(
            "6 blips at 3 bloops/blip" to "6 blips × 3 bloops/blip",
            "6 bloops at 3 bloops/blip" to "6 bloops ÷ 3 bloops/blip",
            "6 blips at 3 blips/blip" to "6 blips × 3 blips/blip",
        )
    }

    @Test
    fun `an amount is for one of the unit on the left`() {
        assertMeanings(
            "6 blips at 3 glims" to "6 blips × 3 glims/blip",
            "6 at 3 glims" to "6 × 3 glims",
            "6 blips at 3 bloops" to "6 blips ÷ 3 bloops",
        )
    }

    @Test
    fun `a reading that makes a rate goes before an amount for one`() {
        assertMeanings(
            "3 zz at 5 hums" to "3 zorks × 5 hums",
            "3 glims at 5 hums" to "3 glims × 5 hums/glim",
            "3 at 5 hums" to "3 × 5 hums",
            "3 glims at 5 hums for 2 zorks" to "3 glims × 5 hums/glim × 2 zorks",
            "3 zz at 5 blips" to "3 glims × 5 blips/glim",
        )
    }

    @Test
    fun `a factor of the left side can match`() {
        assertMeanings(
            "6 zorks/glim at ¤2/zork" to "6 zorks/glim × 2 FRB/zork",
            "6 blips/glim at 3 blips/zork" to "6 blips/glim ÷ 3 blips/zork",
        )
    }

    @Test
    fun `the whole left side counts if the last factor does not match`() {
        assertMeanings(
            "3 zorks + 1 zorklet at ¤2/zork" to "(3 zorks + 1 zorklet) × 2 FRB/zork",
            "6 glims at 3 blips / 2 glims" to "6 glims × (3 blips ÷ 2 glims)",
        )
    }

    @Test
    fun `no side matches`() {
        assertFailures(
            Reason.IncompatibleUnits,
            "6 glims at 3 blips/zork" to "6 glims at 3 blips/zork",
            "6 at 3 blips/zork" to "6 at 3 blips/zork",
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

    @Test
    fun `an amount for each is for each one on the other side`() {
        assertMeanings(
            "5 blips at ¤3 each" to "5 blips × 3 FRB/blip",
            "at ¤3 each for 5 blips" to "5 blips × 3 FRB/blip",
            "5 blips at ¤3/zork each" to "5 blips × 3 FRB/zork/blip",
            "5 blips/zork at ¤3 each" to "5 blips/zork × 3 FRB/blip",
        )
    }

    @Test
    fun `a price does not say how many there are`() {
        assertMeanings(
            "5 each at ¤3" to "5 × 3 FRB",
            "5 blips each at ¤3" to "5 blips × 3 FRB/blip",
            "5 blips each at ¤3/zork" to "5 blips × 3 FRB/zork/blip",
            "5 blips each at ¤3/zork for 8 zorks" to "5 blips × 3 FRB/zork/blip × 8 zorks",
            "5 blips each at 2 glims" to "5 blips × 2 glims/blip",
            "¤6 each at ¤3/zork" to "6 FRB ÷ 3 FRB/zork",
            "8 zorks each at ¤3/zork" to "8 zorks × 3 FRB/zork",
            "8 zorks each at ¤3/zork for 5 gizmos" to "5 gizmos × ((8 zorks × 3 FRB/zork)/gizmo)",
            "8 zorks each at ¤6 / 2 zorks for 5 gizmos" to "5 gizmos × ((8 zorks × (6 FRB ÷ 2 zorks))/gizmo)",
            "8 zorks at ¤3/zork for 5 gizmos" to "8 zorks × (3 FRB/zork ÷ 5 gizmos)",
        )
    }
}
