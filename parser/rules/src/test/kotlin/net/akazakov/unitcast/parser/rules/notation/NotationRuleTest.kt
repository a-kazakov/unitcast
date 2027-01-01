package net.akazakov.unitcast.parser.rules.notation

import net.akazakov.unitcast.parser.core.Reason
import net.akazakov.unitcast.parser.rules.InventedWorld.assertFailures
import net.akazakov.unitcast.parser.rules.InventedWorld.assertMeanings
import org.junit.jupiter.api.Test

class NotationRuleTest {
    @Test
    fun `a number in another notation`() {
        assertMeanings(
            "2026 in roman" to "2026 → roman",
            "0.375 in fraction" to "0.375 → fraction",
            "0.375 fraction" to "0.375 → fraction",
        )
    }

    @Test
    fun `a numeral in capital letters is a number`() {
        assertMeanings(
            "MMXXVI in base 10" to "2026 → base 10",
            "MCMXCIV + 6" to "1994 + 6",
            "3 blips * XIV" to "3 blips × 14",
        )
    }

    @Test
    fun `anything else in letters is none`() {
        assertFailures(
            Reason.UnknownWord,
            "mmxxvi in base 10" to "mmxxvi",
            "IIII in base 10" to "IIII",
            "X in base 10" to "X",
        )
    }

    @Test
    fun `only numbers have a notation`() {
        assertFailures(Reason.IncompatibleUnits, "3 blips in roman" to "3 blips in roman")
    }
}
