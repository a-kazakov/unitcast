package net.akazakov.unitcast.parser.rules.into

import net.akazakov.unitcast.parser.core.Reason
import net.akazakov.unitcast.parser.rules.InventedWorld.assertFailures
import net.akazakov.unitcast.parser.rules.InventedWorld.assertMeanings
import org.junit.jupiter.api.Test

class IntoRuleTest {
    @Test
    fun `it converts`() {
        assertMeanings(
            "5 bloops into blips" to "5 bloops → blips",
            "1 blip + 5 bloops into blorps" to "1 blip + 5 bloops → blorps",
        )
    }

    @Test
    fun `the dimensions differ`() {
        assertFailures(
            Reason.IncompatibleUnits,
            "5 bloops into zorks" to "5 bloops into zorks",
        )
    }

    @Test
    fun `it never divides`() {
        assertFailures(
            Reason.MissingOperator,
            "6 blips into 2 zorks" to "2",
        )
    }

    @Test
    fun `nothing after into`() {
        assertFailures(
            Reason.Incomplete,
            "5 bloops into" to "into",
        )
    }
}
