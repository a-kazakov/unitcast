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
    fun `a unit of another dimension is not a target`() {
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
}
