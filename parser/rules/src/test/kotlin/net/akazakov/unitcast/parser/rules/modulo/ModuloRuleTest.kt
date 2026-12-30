package net.akazakov.unitcast.parser.rules.modulo

import net.akazakov.unitcast.parser.core.Reason
import net.akazakov.unitcast.parser.rules.InventedWorld.assertFailures
import net.akazakov.unitcast.parser.rules.InventedWorld.assertMeanings
import org.junit.jupiter.api.Test

class ModuloRuleTest {
    @Test
    fun `the remainder of a division binds like a division`() {
        assertMeanings(
            "17 modulo 5" to "modulo(17, 5)",
            "1 + 2 * 7 modulo 4" to "1 + modulo(2 × 7, 4)",
            "-7 modulo 2^3" to "modulo(−7, 2^3)",
            "10 blips modulo 3 blips" to "modulo(10 blips, 3 blips)",
            "modulo(17, 5)" to "modulo(17, 5)",
        )
    }

    @Test
    fun `both sides have the same dimension`() {
        assertFailures(
            Reason.IncompatibleUnits,
            "10 blips modulo 3" to "10 blips modulo 3",
        )
    }

    @Test
    fun `nothing after the word`() {
        assertFailures(
            Reason.Incomplete,
            "10 modulo" to "modulo",
        )
    }
}
