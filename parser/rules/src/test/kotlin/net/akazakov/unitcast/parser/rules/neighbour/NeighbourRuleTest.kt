package net.akazakov.unitcast.parser.rules.neighbour

import net.akazakov.unitcast.parser.core.Reason
import net.akazakov.unitcast.parser.rules.InventedWorld.assertFailures
import net.akazakov.unitcast.parser.rules.InventedWorld.assertMeanings
import org.junit.jupiter.api.Test

class NeighbourRuleTest {
    @Test
    fun `descending quantities add up`() {
        assertMeanings(
            "5 bloops 3 blips" to "5 bloops + 3 blips",
            "1 blorp 5 bloops 3 blips" to "1 blorp + 5 bloops + 3 blips",
            "5 bloops 3 in in blorps" to "5 bloops + 3 blips → blorps",
            "¤5 30 froblings" to "5 FRB + 30 froblings",
            "2 zorks ½ zorklets" to "2 zorks + (1 ÷ 2) zorklets",
            "du bloops tri blips" to "2 bloops + 3 blips",
        )
    }

    @Test
    fun `the sum is one value`() {
        assertMeanings(
            "2 * 5 bloops 3 blips" to "2 × (5 bloops + 3 blips)",
            "-5 bloops 3 blips" to "−(5 bloops + 3 blips)",
            "5 bloops 3 blips/zork" to "(5 bloops + 3 blips)/zork",
            "5 bloops 3 blips per zork" to "(5 bloops + 3 blips)/zork",
        )
    }

    @Test
    fun `other neighbours lack an operator`() {
        assertFailures(
            Reason.MissingOperator,
            "3 blips 5 bloops" to "5",
            "5 bloops 3 bloops" to "3",
            "5 bloops 3 zorks" to "3",
            "5 bloops 3" to "3",
            "5 3 blips" to "3",
            "5 blips^2 3 blips^2" to "3",
            "now 3 zorks" to "3",
            "(5 bloops) 3 blips" to "3",
        )
    }

    @Test
    fun `a parenthesis after a value lacks an operator`() {
        assertFailures(
            Reason.MissingOperator,
            "5 bloops (3 blips)" to "(",
            "2(3 + 4)" to "(",
            "6/2(1+2)" to "(",
        )
    }
}
