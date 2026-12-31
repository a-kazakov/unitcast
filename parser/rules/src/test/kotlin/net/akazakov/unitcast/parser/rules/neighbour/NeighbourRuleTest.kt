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

    @Test
    fun `a word may join them`() {
        assertMeanings(
            "5 bloops and 3 blips" to "5 bloops + 3 blips",
            "1 blorp 5 bloops and 3 blips" to "1 blorp + 5 bloops + 3 blips",
        )
    }

    @Test
    fun `a part after the word has the unit before it`() {
        assertMeanings(
            "a bloop and a duono" to "1 bloop + (1 ÷ 2) bloops",
            "2 bloops and 1/2" to "2 bloops + (1 ÷ 2) bloops",
        )
    }

    @Test
    fun `the first unit needs no number before the word`() {
        assertMeanings(
            "bloop and 3 blips" to "1 bloop + 3 blips",
            "bloop and a duono in blips" to "1 bloop + (1 ÷ 2) bloops → blips",
            "bloop kajduono" to "1 bloop + 0.5 bloops",
        )
    }

    @Test
    fun `the word joins nothing else`() {
        assertFailures(
            Reason.Syntax,
            "5 bloops and 3 zorks" to "and",
            "5 bloops and 3" to "and",
            "3 blips and 5 bloops" to "and",
        )
    }

    @Test
    fun `a number after a unit has the part of it that is usual`() {
        assertMeanings(
            "5 zorks 3" to "5 zorks + 3 zorklets",
            "5 zorks 3 zorklets 2" to "5 zorks + 3 zorklets + 2 zorklings",
            "5 zorks 3 in zorklings" to "5 zorks + 3 zorklets → zorklings",
            "5zorks30" to "5 zorks + 30 zorklets",
        )
        assertFailures(
            Reason.MissingOperator,
            "5 bloops 3" to "3",
            "5 zorklets 3 zorks" to "3",
        )
    }

    @Test
    fun `only units with one standard are neighbours`() {
        assertMeanings(
            "5 FRB 3 smidge" to "5 FRB + 3 froblings",
            "5 drecks 3 smidge/zork" to "(5 drecks + 3 drecklings)/zork",
            "5 drecks 3 smidge" to "5 drecks + 3 drecklings",
            "3 smidge" to "3 froblings",
        )
        assertFailures(
            Reason.MissingOperator,
            "5 FRB 3 drecks" to "3",
        )
    }
}
