package net.akazakov.unitcast.parser.rules.numeralbase

import net.akazakov.unitcast.parser.core.Reason
import net.akazakov.unitcast.parser.rules.InventedWorld.assertFailures
import net.akazakov.unitcast.parser.rules.InventedWorld.assertMeanings
import org.junit.jupiter.api.Test

class NumeralBaseRuleTest {
    @Test
    fun `a named base and a numbered one`() {
        assertMeanings(
            "100 in dozenal" to "100 → base 12",
            "100 to base 7" to "100 → base 7",
            "0xff in base 10" to "0xff → base 10",
        )
    }

    @Test
    fun `only numbers have digits`() {
        assertFailures(
            Reason.IncompatibleUnits,
            "3 blips in dozenal" to "3 blips in dozenal",
            "now in dozenal" to "now in dozenal",
        )
    }

    @Test
    fun `an impossible base`() {
        assertFailures(
            Reason.InvalidNumber,
            "100 in base 1" to "base 1",
            "100 in base 37" to "base 37",
            "100 in base 99999999999" to "base 99999999999",
        )
    }

    @Test
    fun `a base without a number`() {
        assertFailures(
            Reason.Syntax,
            "100 in base" to "base",
        )
    }

    @Test
    fun `a percentage is a number`() {
        assertMeanings(
            "5% in base 7" to "5% → base 7",
        )
    }
}
