package net.akazakov.unitcast.parser.rules.conversion

import net.akazakov.unitcast.parser.core.Reason
import net.akazakov.unitcast.parser.rules.InventedWorld.assertFailures
import net.akazakov.unitcast.parser.rules.InventedWorld.assertMeanings
import org.junit.jupiter.api.Test

class ConversionRuleTest {
    @Test
    fun `a unit is a target`() {
        assertMeanings(
            "5 bloops in blips" to "5 bloops → blips",
            "5 bloops to blips" to "5 bloops → blips",
            "5 bloops → blips" to "5 bloops → blips",
            "5 bloops -> blips" to "5 bloops → blips",
            "5 bloops in blips in blorps" to "5 bloops → blips → blorps",
        )
    }

    @Test
    fun `it converts everything on its left`() {
        assertMeanings(
            "5 bloops + 3 blips in blorps" to "5 bloops + 3 blips → blorps",
            "(1 + 1) * 2 bloops in blips" to "(1 + 1) × 2 bloops → blips",
        )
    }

    @Test
    fun `a unit can have the name of the word`() {
        assertMeanings(
            "5 in in in" to "5 blips → blips",
            "5 in in bloops" to "5 blips → bloops",
            "5 in + 3 in in in" to "5 blips + 3 blips → blips",
        )
    }

    @Test
    fun `a reading that fits the target as it is goes first`() {
        assertMeanings(
            "6 zz at 3 glims/zork in zorks" to "6 glims ÷ 3 glims/zork → zorks",
            "6 zz at 3 glims/zork in glims" to "6 zorks × 3 glims/zork → glims",
        )
    }

    @Test
    fun `a name can end with the word`() {
        assertMeanings(
            "5 glim in heavy dax" to "5 glims → heavy daxes",
            "5 glim in" to "5 glim×blips",
            "5 glim in in glim in" to "5 glim×blips → glim×blips",
        )
    }

    @Test
    fun `a multiple that stays below the line goes to its end`() {
        assertMeanings(
            "(6 blips/zork in bloops / 30 zorks) / 2 glims in blips" to
                "(6 blips/zork → bloops/30 zorks) ÷ 2 glims → blips/glim/30 zorks",
        )
    }

    @Test
    fun `an inverse dimension can be converted`() {
        assertMeanings(
            "5 blips/zork in zorks/blip" to "5 blips/zork → zorks/blip",
        )
    }

    @Test
    fun `a word that contains a number divides as this amount`() {
        assertMeanings(
            "5 dollops/gribble" to "5 dollops ÷ 1000 FRB",
        )
    }

    @Test
    fun `a zone, a percentage and a number base are targets`() {
        assertMeanings(
            "noon in far away" to "Dudeka 29, 2026, 12:00 late home → far away",
            "noon in far away in home" to "Dudeka 30, 2026, 12:00 late far away → home",
            "0.5 to %" to "0.5 → %",
            "255 in base 16" to "255 → base 16",
            "now in unix" to "Dudeka 29, 2026, 9:36 late home → unix",
        )
    }

    @Test
    fun `a quantity in a quantity divides`() {
        assertMeanings(
            "6 blips in 2 zorks" to "6 blips ÷ 2 zorks",
            "6 blips + 1 bloop in 2 zorks" to "(6 blips + 1 bloop) ÷ 2 zorks",
            "6 in in 2 zorks" to "6 blips ÷ 2 zorks",
        )
    }

    @Test
    fun `a quantity that cancels a denominator multiplies`() {
        assertMeanings(
            "¤5/zork in 3 zorklets" to "5 FRB/zork × 3 zorklets",
            "5 hums in 3 zorks" to "5 hums × 3 zorks",
            "(¤5 + 3 froblings)/zork in 3 zorks" to "(5 FRB + 3 froblings)/zork × 3 zorks",
            "(5 blips + 3 blips)/bloop in 3 bloops" to "(5 blips + 3 blips)/bloop × 3 bloops",
            "5 bloops 3 blips per blorp in 3 blorps" to "(5 bloops + 3 blips)/blorp × 3 blorps",
        )
    }

    @Test
    fun `a unit without a number is one of it`() {
        assertMeanings(
            "¤/zork in froblings/zorklet" to "1 FRB/zork → froblings/zorklet",
            "bloop in blips" to "1 bloop → blips",
        )
    }

    @Test
    fun `the dimensions differ`() {
        assertFailures(
            Reason.IncompatibleUnits,
            "5 bloops in zorks" to "5 bloops in zorks",
            "5 to blips" to "5 to blips",
            "now in blips" to "now in blips",
            "5 bloops in far away" to "5 bloops in far away",
            "5 bloops in %" to "5 bloops in %",
        )
    }

    @Test
    fun `a number is not a target`() {
        assertFailures(
            Reason.MissingOperator,
            "5 bloops in 3" to "3",
            "5 in 3 zorks" to "3",
        )
    }

    @Test
    fun `nothing after the word`() {
        assertFailures(
            Reason.Incomplete,
            "5 zorks in" to "in",
            "5 bloops to" to "to",
            "5 bloops →" to "→",
        )
    }

    @Test
    fun `a unit without a number is one of it before any conversion`() {
        assertMeanings(
            "bloop blips" to "1 bloop → blips",
            "bloop into blips" to "1 bloop → blips",
            "bloop → blips" to "1 bloop → blips",
            "blips/zork zorks/blip" to "1 blip/zork → zorks/blip",
        )
    }

    @Test
    fun `a unit before an amount of its dimension is the target`() {
        assertMeanings(
            "blips in a bloop" to "1 bloop → blips",
            "blips in 3 bloops" to "3 bloops → blips",
            "blips in 1 bloop + 2 bloops" to "1 bloop + 2 bloops → blips",
            "blips in 3 zorks" to "1 blip ÷ 3 zorks",
        )
    }

    @Test
    fun `a unit alone is not a value`() {
        assertFailures(
            Reason.Syntax,
            "bloop" to "bloop",
            "bloop + 3 blips" to "bloop",
        )
    }

    @Test
    fun `a target may be for an amount`() {
        assertMeanings(
            "5 blips/zork in blips/100 zorks" to "5 blips/zork → blips/100 zorks",
            "5 blips/zork in blips per 100 zorklets" to "5 blips/zork → blips/100 zorklets",
        )
        assertFailures(
            Reason.Syntax,
            "5 blips/zork in blips/1.5 zorks" to "/",
        )
    }

    @Test
    fun `a target for what stands above the line keeps the units below it`() {
        assertMeanings(
            "5 bloops/zork in blips" to "5 bloops/zork → blips/zork",
            "5 bloops / 2 zorks in blips" to "5 bloops ÷ 2 zorks → blips/zork",
            "5 bloops/zork blips" to "5 bloops/zork → blips/zork",
            "8 zorks/FRB at 2 bloops/zork in blips" to "8 zorks/FRB × 2 bloops/zork → blips/FRB",
        )
        assertFailures(
            Reason.IncompatibleUnits,
            "5 bloops/zork in zorklets" to "5 bloops/zork in zorklets",
            "5 hums in fizzles" to "5 hums in fizzles",
        )
    }
}
