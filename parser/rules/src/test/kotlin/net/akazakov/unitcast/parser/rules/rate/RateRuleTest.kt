package net.akazakov.unitcast.parser.rules.rate

import net.akazakov.unitcast.parser.core.Reason
import net.akazakov.unitcast.parser.rules.InventedWorld.assertFailures
import net.akazakov.unitcast.parser.rules.InventedWorld.assertMeanings
import org.junit.jupiter.api.Test

class RateRuleTest {
    @Test
    fun `next to a unit without a fixed size it is one of it`() {
        assertMeanings(
            "rate FRB" to "1 FRB",
            "rate of FRB" to "1 FRB",
            "FRB rate" to "1 FRB",
            "rate FRB in dreck" to "1 FRB → drecks",
            "FRB rate in dreck" to "1 FRB → drecks",
        )
    }

    @Test
    fun `other units have no rate`() {
        assertFailures(Reason.Syntax, "rate blip" to "rate", "blip rate" to "rate")
    }
}
