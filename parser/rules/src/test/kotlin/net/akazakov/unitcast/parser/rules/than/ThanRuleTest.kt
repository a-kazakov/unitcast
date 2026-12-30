package net.akazakov.unitcast.parser.rules.than

import net.akazakov.unitcast.parser.core.Reason
import net.akazakov.unitcast.parser.rules.InventedWorld.assertFailures
import net.akazakov.unitcast.parser.rules.InventedWorld.assertMeanings
import org.junit.jupiter.api.Test

class ThanRuleTest {
    @Test
    fun `a part more or less`() {
        assertMeanings(
            "20% more than 80" to "80 + 20% × 80",
            "20% less than 80 blips" to "80 blips − 20% × 80 blips",
        )
    }

    @Test
    fun `an amount more or less`() {
        assertMeanings(
            "3 blips more than 2 bloops" to "2 bloops + 3 blips",
            "3 less than 10" to "10 − 3",
        )
    }

    @Test
    fun `it binds to the next value only`() {
        assertMeanings(
            "3 more than 10 * 2" to "(10 + 3) × 2",
        )
    }

    @Test
    fun `the dimensions differ`() {
        assertFailures(
            Reason.IncompatibleUnits,
            "3 blips more than 2 zorks" to "3 blips more than 2 zorks",
            "3 less than 2 zorks" to "3 less than 2 zorks",
            "3 zorks more than now" to "3 zorks more than now",
        )
    }

    @Test
    fun `half of the phrase or nothing after it`() {
        assertFailures(
            Reason.Incomplete,
            "3 more" to "more",
            "3 less than" to "than",
        )
    }
}
