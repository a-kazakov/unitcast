package net.akazakov.unitcast.parser.rules.per

import net.akazakov.unitcast.parser.core.Reason
import net.akazakov.unitcast.parser.rules.InventedWorld.assertFailures
import net.akazakov.unitcast.parser.rules.InventedWorld.assertMeanings
import org.junit.jupiter.api.Test

class PerRuleTest {
    @Test
    fun `a unit after per is part of the unit`() {
        assertMeanings(
            "5 blips per zork" to "5 blips/zork",
            "5 glims per blip per zork" to "5 glims/blip/zork",
            "7 blips/zork per zork" to "7 blips/zork/zork",
            "5 blips/zork in bloops per zorklet" to "5 blips/zork → bloops/zorklet",
        )
    }

    @Test
    fun `a quantity cancels a written denominator`() {
        assertMeanings(
            "5 ¤/zork per 3 zorklets" to "5 FRB/zork × 3 zorklets",
            "¤5/zork per 3 zorklets" to "5 FRB/zork × 3 zorklets",
            "(2 blips/zork + 3 bloops/zork) per 1 zork" to "(2 blips/zork + 3 bloops/zork) × 1 zork",
            "2 dollops/9 bloops per 3 blips" to "2 dollops/9 bloops × 3 blips",
        )
    }

    @Test
    fun `a quantity divides if there is nothing to cancel`() {
        assertMeanings(
            "6 blips per 2 zorks" to "6 blips ÷ 2 zorks",
            "6 per 2 zorks" to "6 ÷ 2 zorks",
            "5 blips/zork per 2 glims" to "5 blips/zork ÷ 2 glims",
        )
    }

    @Test
    fun `an implied denominator is not written`() {
        assertMeanings(
            "5 hums per 2 zorks" to "5 hums ÷ 2 zorks",
        )
    }

    @Test
    fun `two units of one dimension ask for their ratio`() {
        assertMeanings(
            "blips per bloop" to "1 bloop → blips",
            "2 * blips per blorp" to "2 × (1 blorp → blips)",
        )
    }

    @Test
    fun `the ratio has the unit on its left`() {
        assertFailures(
            Reason.IncompatibleUnits,
            "blips per blorp + 1" to "blips per blorp + 1",
        )
    }

    @Test
    fun `two units of different dimensions are not a ratio`() {
        assertFailures(
            Reason.Syntax,
            "blips per zork" to "blips",
        )
    }

    @Test
    fun `a side without a unit is incompatible`() {
        assertFailures(
            Reason.IncompatibleUnits,
            "6 blips per 2" to "6 blips per 2",
            "now per 2 zorks" to "now per 2 zorks",
        )
    }

    @Test
    fun `nothing after per`() {
        assertFailures(
            Reason.Incomplete,
            "5 blips per" to "per",
            "¤5/zork per" to "per",
        )
    }

    @Test
    fun `a denominator of the same dimension is cancelled too`() {
        assertMeanings(
            "60 blips/2 bloops per 6 bloops" to "60 blips ÷ 2 bloops × 6 bloops",
            "60 blips/bloop per 6 bloops" to "60 blips/bloop × 6 bloops",
            "60 blips/2 bloops/3 zorks per 6 bloops" to "60 blips ÷ 2 bloops ÷ 3 zorks × 6 bloops",
        )
    }

    @Test
    fun `a word with a number in it is not a form of an answer`() {
        assertMeanings(
            "gribble per FRB" to "1000 FRB/FRB",
            "FRB per gribble" to "1000 FRB → FRB",
        )
    }

    @Test
    fun `a slash between two units at the beginning`() {
        assertMeanings(
            "bloops/blip" to "1 blip → bloops",
            "bloop / blip" to "1 blip → bloops",
        )
        assertFailures(
            Reason.Syntax,
            "bloops/zork" to "bloops",
        )
    }
}
