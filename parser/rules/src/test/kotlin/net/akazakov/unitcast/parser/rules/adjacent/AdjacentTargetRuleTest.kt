package net.akazakov.unitcast.parser.rules.adjacent

import net.akazakov.unitcast.parser.core.Reason
import net.akazakov.unitcast.parser.rules.InventedWorld.assertFailures
import net.akazakov.unitcast.parser.rules.InventedWorld.assertMeanings
import org.junit.jupiter.api.Test

class AdjacentTargetRuleTest {
    @Test
    fun `a unit at the end is a target`() {
        assertMeanings(
            "5 bloops blips" to "5 bloops → blips",
            "¤50 froblings" to "50 FRB → froblings",
            "5 bloops + 3 blips blorps" to "5 bloops + 3 blips → blorps",
            "5 bloops 3 blips blorps" to "5 bloops + 3 blips → blorps",
            "(¤20 + 10 froblings)/zork froblings/zork" to "(20 FRB + 10 froblings)/zork → froblings/zork",
        )
    }

    @Test
    fun `whatever has a meaning already keeps it`() {
        assertMeanings(
            "5 bloops 3 blips" to "5 bloops + 3 blips",
            "5 heavy dax" to "5 heavy daxes",
            "5 bloops in in" to "5 bloops → blips",
        )
    }

    @Test
    fun `a unit after a number belongs to it even if that is an error`() {
        assertFailures(
            Reason.IncompatibleUnits,
            "6 bloops/blorp at 2 bloops/1 blip" to "6 bloops/blorp at 2 bloops/1 blip",
        )
    }

    @Test
    fun `a word for a conversion is a unit if it ends the query and fits`() {
        assertMeanings(
            "5 bloops in" to "5 bloops → blips",
            "5 bloops + 3 blips in" to "5 bloops + 3 blips → blips",
            "5 bloops in blorps" to "5 bloops → blorps",
            "5 bloops 3 in" to "5 bloops + 3 blips",
        )
        assertFailures(Reason.Incomplete, "5 zorks in" to "in", "5 bloops to" to "to")
    }

    @Test
    fun `a unit of another dimension is no target`() {
        assertFailures(
            Reason.Syntax,
            "5 bloops zorks" to "zorks",
            "5 bloops zorks/blip" to "zorks",
            "5 bloops blips + 3 blips" to "blips",
        )
    }

    @Test
    fun `a number has no unit to convert`() {
        assertMeanings("5 blips" to "5 blips")
        assertFailures(Reason.Syntax, "now blips" to "blips")
    }

    @Test
    fun `every other target needs no word either`() {
        assertMeanings(
            "5 blips/zork zorks/blip" to "5 blips/zork → zorks/blip",
            "noon home far away" to "Dudeka 29, 2026, 12:00 late home → far away",
            "now unix" to "Dudeka 29, 2026, 9:36 late home → unix",
            "255 base 16" to "255 → base 16",
        )
    }

    @Test
    fun `a word for hundredths belongs to the number before it`() {
        assertMeanings(
            "20% on 5" to "5 + 20% × 5",
        )
    }

    @Test
    fun `a percentage is no target without a word`() {
        assertFailures(
            Reason.IncompatibleUnits,
            "20% on 5%" to "20% on 5%",
        )
    }
}
