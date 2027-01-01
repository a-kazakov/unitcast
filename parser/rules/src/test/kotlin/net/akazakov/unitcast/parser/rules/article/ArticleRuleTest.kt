package net.akazakov.unitcast.parser.rules.article

import net.akazakov.unitcast.parser.core.Reason
import net.akazakov.unitcast.parser.rules.InventedWorld.assertFailures
import net.akazakov.unitcast.parser.rules.InventedWorld.assertMeanings
import org.junit.jupiter.api.Test

class ArticleRuleTest {
    @Test
    fun `before a unit it is one`() {
        assertMeanings(
            "a blip" to "1 blip",
            "a blip in bloops" to "1 blip → bloops",
            "3 blips + a bloop" to "3 blips + 1 bloop",
            "a blip/zork" to "1 blip/zork",
        )
    }

    @Test
    fun `between two units it divides`() {
        assertMeanings(
            "3 blips a zork" to "3 blips/zork",
            "¤3 each blip" to "3 FRB/blip",
            "¤3 a blip for 2 blips" to "3 FRB/blip × 2 blips",
        )
    }

    @Test
    fun `each before a quantity cancels or divides`() {
        assertMeanings(
            "¤3/zork each 2 zorks" to "3 FRB/zork × 2 zorks",
            "¤3 each 2 zorks" to "3 FRB ÷ 2 zorks",
            "5 blips each 2 zorks" to "5 blips ÷ 2 zorks",
            "5 gizmos each 2 blips" to "5 gizmos ÷ 2 blips",
            "5 zorks each 2 zorks" to "5 zorks ÷ 2 zorks",
            "5 blips each 2 zorks / 3" to "5 blips ÷ 2 zorks ÷ 3",
            "5 blips each 2 zorks / 3 glims" to "5 blips ÷ 2 zorks ÷ 3 glims",
            "5 zorks each 2 blips for 3 zorks" to "3 zorks ÷ (5 zorks ÷ 2 blips)",
            "5 zorks each 2 zorks for 3 zorks" to "5 zorks ÷ 2 zorks × 3 zorks",
            "5 zorks each 2 zorks for 3 zorklets" to "5 zorks ÷ 2 zorks × 3 zorklets",
            "5 zorks each 2 zorks / 3 blips" to "5 zorks ÷ 2 zorks ÷ 3 blips",
        )
    }

    @Test
    fun `a side without a unit is incompatible`() {
        assertFailures(
            Reason.IncompatibleUnits,
            "¤3 each 2" to "¤3 each 2",
            "now each 2 zorks" to "now each 2 zorks",
        )
    }

    @Test
    fun `an article needs a unit`() {
        assertFailures(
            Reason.Syntax,
            "a 3 blips" to "a",
            "a now" to "a",
        )
    }

    @Test
    fun `without anything after it an article is incomplete, and each leaves the amount as it is`() {
        assertFailures(
            Reason.Incomplete,
            "3 blips a" to "a",
        )
        assertMeanings("3 blips each" to "3 blips", "¤3 each * 5" to "5 × 3 FRB")
    }

    @Test
    fun `an amount for each times how many things there are is the total`() {
        assertMeanings(
            "¤3 each * 5 gizmos" to "5 gizmos × 3 FRB/gizmo",
            "5 gizmos * ¤3 each" to "5 gizmos × 3 FRB/gizmo",
            "(¤3 each) * 5 gizmos" to "5 gizmos × 3 FRB/gizmo",
            "2 zorks each * 5 gizmos" to "5 gizmos × 2 zorks/gizmo",
            "-¤3 each * 5 gizmos" to "5 gizmos × (−3 FRB/gizmo)",
            "¤3 each a zork * 5 gizmos" to "5 gizmos × 3 FRB/zork/gizmo",
            "5 gizmos * 2 zorks each in zorklets" to "5 gizmos × 2 zorks/gizmo → zorklets",
            "5 gizmos * 2 zorks³ each in cubic zorklets" to "5 gizmos × 2 zorks^3/gizmo → zorklets^3",
            "¤3 each * 5 gizmos + ¤2" to "5 gizmos × 3 FRB/gizmo + 2 FRB",
        )
    }

    @Test
    fun `an amount for each goes with nothing else`() {
        assertIncompatible(
            "¤3 each * 5 blips",
            "¤3 each / 5 gizmos",
            "¤3 each + ¤2",
            "¤3 each * ¤2",
            "¤3/gizmo each * 5 gizmos",
            "¤3 each * 5 gizmos/zork",
            "8 zorks each * ¤3/zork",
        )
    }

    @Test
    fun `each says nothing if the amount after it may be for each one`() {
        assertFailures(
            Reason.MissingOperator,
            "5 gizmos each ¤3" to "¤",
            "5 gizmos each ¤3/zork" to "¤",
            "8 zorks each ¤3/zork" to "¤",
        )
        assertFailures(Reason.Syntax, "¤5 each 2 gizmos" to "gizmos", "6 blips each 3 blips/zork" to "blips")
    }

    private fun assertIncompatible(vararg queries: String) =
        assertFailures(Reason.IncompatibleUnits, *queries.map { it to it }.toTypedArray())
}
