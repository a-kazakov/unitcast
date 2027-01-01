package net.akazakov.unitcast.parser.rules.change

import net.akazakov.unitcast.parser.core.Reason
import net.akazakov.unitcast.parser.rules.InventedWorld.assertFailures
import net.akazakov.unitcast.parser.rules.InventedWorld.assertMeanings
import org.junit.jupiter.api.Test

class ChangeRuleTest {
    @Test
    fun `the difference as a part of the old value`() {
        assertMeanings(
            "percent-change from 50 to 75" to "(75 − 50) ÷ 50 → %",
            "percent-change 50 to 75" to "(75 − 50) ÷ 50 → %",
            "percent-change between 50 and 75" to "(75 − 50) ÷ 50 → %",
            "percent-change from 2 bloops to 3 bloops" to "(3 bloops − 2 bloops) ÷ 2 bloops → %",
        )
    }

    @Test
    fun `the size of an old value below zero has no sign`() {
        assertMeanings(
            "percent-change from -50 to 75" to "(75 − (−50)) ÷ absolute(−50) → %",
            "percent-change from (10 - 60) to 75" to "(75 − (10 − 60)) ÷ absolute(10 − 60) → %",
            "percent-change from -2 bloops to 3 bloops" to "(3 bloops − (−2 bloops)) ÷ absolute(−2 bloops) → %",
            "percent-change from 50 to -75" to "(−75 − 50) ÷ 50 → %",
        )
    }

    @Test
    fun `both values have one dimension`() {
        assertFailures(
            Reason.IncompatibleUnits,
            "percent-change from 2 blips to 3 zorks" to "percent-change from 2 blips to 3 zorks",
        )
    }

    @Test
    fun `a change needs two values`() {
        assertFailures(Reason.Syntax, "percent-change 50" to "percent")
    }
}
