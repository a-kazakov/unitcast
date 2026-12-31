package net.akazakov.unitcast.parser.rules.percent

import net.akazakov.unitcast.parser.core.Reason
import net.akazakov.unitcast.parser.rules.InventedWorld.assertFailures
import net.akazakov.unitcast.parser.rules.InventedWorld.assertMeanings
import org.junit.jupiter.api.Test

class PercentRuleTest {
    @Test
    fun `of multiplies`() {
        assertMeanings(
            "20% of 80" to "20% × 80",
            "20 percent of 80 blips" to "20% × 80 blips",
            "0.5 of 80 blips" to "0.5 × 80 blips",
            "10% of 20% of 50" to "10% × (20% × 50)",
        )
    }

    @Test
    fun `off takes a part or an amount away`() {
        assertMeanings(
            "20% off 80 blips" to "80 blips − 20% × 80 blips",
            "80 blips off 20%" to "80 blips − 20% × 80 blips",
            "2 bloops off 20% off 80 bloops" to "80 bloops − 20% × 80 bloops − 2 bloops",
            "3 blips off 2 bloops" to "2 bloops − 3 blips",
            "10% off 20% off 80" to "80 − 20% × 80 − 10% × (80 − 20% × 80)",
            "5% off 20%" to "20% − 5%",
            "80 blips 20% off" to "80 blips − 20% × 80 blips",
            "80 blips + 20 blips - 20% off" to "80 blips + 20 blips − 20% × (80 blips + 20 blips)",
        )
    }

    @Test
    fun `on adds a part`() {
        assertMeanings(
            "20% on 80 blips" to "80 blips + 20% × 80 blips",
        )
    }

    @Test
    fun `they bind to the next value only`() {
        assertMeanings(
            "20% off ¤80 + ¤10" to "80 FRB − 20% × 80 FRB + 10 FRB",
            "20% of 80 * 2" to "20% × 80 × 2",
        )
    }

    @Test
    fun `a percentage after a sign is a fraction of the left side`() {
        assertMeanings(
            "80 + 10%" to "80 + 10% × 80",
            "80 blips - 10%" to "80 blips − 10% × 80 blips",
            "100 + 10% - 10%" to "100 + 10% × 100 − 10% × (100 + 10% × 100)",
        )
    }

    @Test
    fun `percentages add up`() {
        assertMeanings(
            "10% + 20%" to "10% + 20%",
            "5% + 3" to "5% + 3",
            "20% - 5%" to "20% − 5%",
        )
    }

    @Test
    fun `a percentage can be a factor and a target`() {
        assertMeanings(
            "80 * 110%" to "80 × 110%",
            "3 blips / 2 bloops in %" to "3 blips ÷ 2 bloops → %",
            "(1 + 1)%" to "(1 + 1)%",
        )
    }

    @Test
    fun `other operands are incompatible`() {
        assertFailures(
            Reason.IncompatibleUnits,
            "3 blips of 80" to "3 blips of 80",
            "3 blips on 80 blips" to "3 blips on 80 blips",
            "20% on 5%" to "20% on 5%",
            "3 blips off 80 zorks" to "3 blips off 80 zorks",
            "20% of now" to "20% of now",
            "20% off now" to "20% off now",
            "now + 5%" to "now + 5%",
        )
    }

    @Test
    fun `nothing after the word`() {
        assertFailures(
            Reason.Incomplete,
            "20% of" to "of",
            "20% off" to "off",
            "20% on" to "on",
        )
    }

    @Test
    fun `a percentage is a number inside a function`() {
        assertMeanings(
            "squareroot(25%)" to "squareroot(25%)",
            "sine(50%)" to "sine(50% × 1 whirl)",
            "sine(50% × 1 whirl)" to "sine(50% × 1 whirl)",
        )
    }

    @Test
    fun `a number below one is a fraction of the base`() {
        assertMeanings(
            "duono off 80 blips" to "80 blips − 1 ÷ 2 × 80 blips",
            "0.5 off 80" to "80 − 0.5 × 80",
            "3 off 80" to "80 − 3",
        )
    }
}
