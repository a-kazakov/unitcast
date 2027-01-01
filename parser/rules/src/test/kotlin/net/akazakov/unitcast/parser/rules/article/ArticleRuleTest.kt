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
        )
    }

    @Test
    fun `a price after each is the one for each`() {
        assertMeanings(
            "5 blips each ¤3" to "5 blips × 3 FRB/blip",
            "5 blips each ¤3/zork" to "5 blips × 3 FRB/zork/blip",
            "5 blips each ¤3/blip" to "5 blips × 3 FRB/blip",
            "5 blips each ¤3/bloop" to "5 blips × 3 FRB/bloop",
            "5 blips each 2 zorks/blip" to "5 blips × 2 zorks/blip",
        )
    }

    @Test
    fun `a rate for what each one has is applied as a rate`() {
        assertMeanings(
            "¤3/zork * 8 zorks each" to "3 FRB/zork × 8 zorks",
            "8 zorks each * ¤3/zork" to "8 zorks × 3 FRB/zork",
            "5 gizmos * (¤3/zork * 8 zorks each)" to "5 gizmos × ((3 FRB/zork × 8 zorks)/gizmo)",
        )
    }

    @Test
    fun `two rates for the same do not make a total`() {
        assertFailures(Reason.IncompatibleUnits, "5 blips/zork * (¤3/zork each)" to "5 blips/zork * (¤3/zork each)")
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
    fun `an amount for each times how many there are is the total`() {
        assertMeanings(
            "¤3 each * 5 blips" to "5 blips × 3 FRB/blip",
            "5 blips * ¤3 each" to "5 blips × 3 FRB/blip",
            "(¤3 each) * 5 blips" to "5 blips × 3 FRB/blip",
            "5 zorks/blip each * 2 blips" to "5 zorks/blip × 2 blips",
            "-¤3 each * 5 blips" to "5 blips × (−3 FRB/blip)",
            "¤3 each a zork * 5 blips" to "5 blips × 3 FRB/zork/blip",
            "(¤3 each + ¤2 each) * 5 blips" to "5 blips × ((3 FRB + 2 FRB)/blip)",
            "(¤3 each / 2) * 5 blips" to "5 blips × ((3 FRB ÷ 2)/blip)",
            "5 blips * (10% off ¤3 each)" to "5 blips × ((3 FRB − 10% × 3 FRB)/blip)",
        )
    }
}
