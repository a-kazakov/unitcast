package net.akazakov.unitcast.parser.rules.by

import net.akazakov.unitcast.parser.core.Reason
import net.akazakov.unitcast.parser.rules.InventedWorld.assertFailures
import net.akazakov.unitcast.parser.rules.InventedWorld.assertMeanings
import org.junit.jupiter.api.Test

class ByRuleTest {
    @Test
    fun `amounts of different kinds are not sides`() {
        assertFailures(Reason.IncompatibleUnits, "3 blips by 4 zorks" to "3 blips by 4 zorks")
    }

    @Test
    fun `it multiplies`() {
        assertMeanings(
            "3 by 4" to "3 × 4",
            "3 blips by 4 bloops" to "3 blips × 4 bloops",
            "3 by 4 by 5" to "3 × 4 × 5",
            "3 blips by 4" to "3 blips × 4",
        )
    }

    @Test
    fun `numbers take the unit at the end of the chain`() {
        assertMeanings(
            "3 by 4 blips" to "3 blips × 4 blips",
            "3 by 4 by 5 blips" to "3 blips × 4 blips × 5 blips",
            "3 by 4 blips by 5" to "3 blips × 4 blips × 5",
            "3 by 4 blips in bloops^2" to "3 blips × 4 blips → bloops^2",
        )
    }

    @Test
    fun `other numbers keep their meaning`() {
        assertMeanings(
            "(3) by 4 blips" to "3 × 4 blips",
            "(3 by 4) by 5 blips" to "3 × 4 × 5 blips",
            "50% by 4 blips" to "50% × 4 blips",
            "0.5 of 3 by 4 blips" to "0.5 × (3 blips × 4 blips)",
        )
    }

    @Test
    fun `a word that also divides multiplies only sides`() {
        assertMeanings(
            "3 blips pote 4 bloops" to "3 blips × 4 bloops",
            "3 pote 4" to "3 × 4",
            "3 glims pote 4 glims" to "3 glims ÷ 4 glims",
            "3 glims pote 4 glims pote 2" to "3 glims ÷ (4 glims × 2)",
            "3 glims by 4 glims" to "3 glims × 4 glims",
        )
    }

    @Test
    fun `a moment has no sides`() {
        assertFailures(
            Reason.IncompatibleUnits,
            "now by 3" to "now by 3",
        )
    }

    @Test
    fun `nothing after by`() {
        assertFailures(
            Reason.Incomplete,
            "3 by" to "by",
        )
    }
}
