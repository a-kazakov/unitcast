package net.akazakov.unitcast.parser.core.tree

import net.akazakov.unitcast.parser.core.TinyWorld
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class MeaningTest {
    @Test
    fun `notation does not matter`() {
        assertSame("1/2", "0.5")
        assertSame("1 - 0.5", ".50")
        assertSame("5 blips / 2 * 3", "5 blips * 1.5")
        assertSame("(5 blips)", "¤5")
        assertSame("3 zorks * (2 zorks * 4)", "3 zorks * 2 zorks * 4")
        assertSame("5 blip*zork", "5 zork*blip")
        assertSame("5/zork", "5 / (1 zork)")
        assertSame("(5 blips + 1 blip)/zork", "((5 blips) + 1 blip)/zork")
        assertSame("-(5 blips + 1 blip)/zork", "-((5 blips + 1 blip)/zork)")
        assertSame("5 blips/zork → blip/zork", "5 blip*zork^-1 → blip*zork^-1")
    }

    @Test
    fun `everything else does`() {
        assertDifferent("5 blips", "5 zorks")
        assertDifferent("5 blips + 3 blips", "3 blips + 5 blips")
        assertDifferent("5 blips * 3 zorks", "5 blips / 3 zorks")
        assertDifferent("5 blips → blips", "5 blips")
        assertDifferent("(5 blips + 1 blip)/zork", "(5 blips + 1 blip)/blip")
        assertDifferent("-(5 blips + 1 blip)", "5 blips + 1 blip")
        assertDifferent("pi", "3.14")
        assertDifferent("3!", "6")
        assertDifferent("root(4)", "log2(4)")
        assertDifferent("-(5!)", "(-5)!")
        assertDifferent("1/0", "2/0")
    }

    private fun assertSame(left: String, right: String) = assertMeaning(true, left, right)

    private fun assertDifferent(left: String, right: String) = assertMeaning(false, left, right)

    private fun assertMeaning(isSame: Boolean, left: String, right: String) {
        val trees = listOf(left, right).map { TinyWorld.treeOf(it) }

        assertEquals(isSame, trees[0].hasSameMeaningAs(trees[1])) { "$left and $right" }
    }
}
