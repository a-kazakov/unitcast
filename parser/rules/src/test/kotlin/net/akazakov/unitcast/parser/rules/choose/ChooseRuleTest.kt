package net.akazakov.unitcast.parser.rules.choose

import net.akazakov.unitcast.parser.core.Reason
import net.akazakov.unitcast.parser.rules.InventedWorld.assertFailures
import net.akazakov.unitcast.parser.rules.InventedWorld.assertMeanings
import org.junit.jupiter.api.Test

class ChooseRuleTest {
    @Test
    fun `a number of combinations`() {
        assertMeanings(
            "5 choose 2" to "combinations(5, 2)",
            "(2 + 3) choose 2 / 4" to "combinations(2 + 3, 2) ÷ 4",
        )
    }

    @Test
    fun `only numbers can be chosen`() {
        assertFailures(
            Reason.IncompatibleUnits,
            "5 blips choose 2" to "5 blips choose 2",
            "5 choose 2 blips" to "5 choose 2 blips",
            "5 choose 2%" to "5 choose 2%",
        )
    }

    @Test
    fun `nothing after choose`() {
        assertFailures(
            Reason.Incomplete,
            "5 choose" to "choose",
        )
    }
}
