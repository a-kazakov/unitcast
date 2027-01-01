package net.akazakov.unitcast.ui

import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import org.junit.Assert.assertEquals
import org.junit.Test

/** A window of 400 × 900 whose bottom 300 are the keyboard. */
class MenuPositionTest {
    private val visible = IntSize(400, 600)

    private fun place(top: Int, menu: IntSize, direction: LayoutDirection = LayoutDirection.Ltr): IntOffset =
        MenuPosition(height = 900, start = 12, margin = 8)
            .calculatePosition(IntRect(12, top, 388, top + 100), visible, direction, menu)

    @Test
    fun `a menu is below its answer, even over the keyboard`() {
        assertEquals(IntOffset(24, 300), place(top = 200, IntSize(150, 292)))
        assertEquals(IntOffset(24, 500), place(top = 400, IntSize(150, 292)))
        assertEquals(IntOffset(24, 500), place(top = 400, IntSize(150, 392)))
    }

    @Test
    fun `a menu is above its answer if there is no room below`() {
        assertEquals(IntOffset(24, 8), place(top = 401, IntSize(150, 393)))
        assertEquals(IntOffset(24, 499), place(top = 400, IntSize(150, 393)))
    }

    @Test
    fun `a menu stays in the window`() {
        assertEquals(IntOffset(24, 192), place(top = 200, IntSize(150, 700)))
        assertEquals(IntOffset(24, 0), place(top = 200, IntSize(150, 900)))
        assertEquals(IntOffset(12, 300), place(top = 200, IntSize(380, 100)))
        assertEquals(10, place(top = 200, IntSize(382, 100)).x)
    }

    @Test
    fun `from right to left it begins at the other end`() {
        assertEquals(IntOffset(226, 300), place(top = 200, IntSize(150, 100), LayoutDirection.Rtl))
    }

    @Test
    fun `a menu that the edge moves still grows out of its anchor`() {
        val position = MenuPosition(height = 900, start = 0, margin = 8)
        fun place(anchor: IntRect, direction: LayoutDirection): Pair<Int, Float> {
            val place = position.calculatePosition(anchor, visible, direction, IntSize(200, 100))
            return place.x to position.transformOrigin.pivotFractionX
        }
        assertEquals(192 to 0.74f, place(IntRect(340, 0, 388, 48), LayoutDirection.Ltr))
        assertEquals(8 to 0.26f, place(IntRect(12, 0, 60, 48), LayoutDirection.Rtl))
        assertEquals(100 to 0f, place(IntRect(100, 0, 148, 48), LayoutDirection.Ltr))
    }
}
