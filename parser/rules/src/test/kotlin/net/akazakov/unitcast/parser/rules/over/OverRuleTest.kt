package net.akazakov.unitcast.parser.rules.over

import net.akazakov.unitcast.parser.core.Reason
import net.akazakov.unitcast.parser.rules.InventedWorld.assertFailures
import net.akazakov.unitcast.parser.rules.InventedWorld.assertMeanings
import org.junit.jupiter.api.Test

class OverRuleTest {
    @Test
    fun `it cancels a denominator`() {
        assertMeanings(
            "¤5/zork over 3 zorklets" to "5 FRB/zork × 3 zorklets",
            "5 hums over 3 zorks" to "5 hums × 3 zorks",
            "(¤5 + 3 froblings)/zork over 3 zorks" to "(5 FRB + 3 froblings)/zork × 3 zorks",
        )
    }

    @Test
    fun `it divides if there is nothing to cancel`() {
        assertMeanings(
            "300 blips over 5 zorks" to "300 blips ÷ 5 zorks",
            "6 over 3" to "6 ÷ 3",
        )
    }

    @Test
    fun `nothing to divide`() {
        assertFailures(Reason.IncompatibleUnits, "now over 3 zorks" to "now over 3 zorks")
        assertFailures(Reason.Incomplete, "5 blips over" to "over")
    }
}
