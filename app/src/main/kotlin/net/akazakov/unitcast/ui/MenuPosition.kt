package net.akazakov.unitcast.ui

import androidx.compose.material3.DropdownMenuPopupPositionProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection

/**
 * Puts a menu below or above its anchor and not on it, if there is any room. The keyboard counts as room too, though as
 * the
 * last one: the menu is above it, in a window of this [height]. It begins [start] pixels after the anchor and stays
 * [margin] pixels away from the edges.
 */
internal class MenuPosition(private val height: Int, private val start: Int, private val margin: Int) :
    DropdownMenuPopupPositionProvider {
    override var transformOrigin by mutableStateOf(TransformOrigin.Center)
        private set

    /** The [windowSize] is what the keyboard leaves of the window. */
    override fun calculatePosition(
        anchorBounds: IntRect,
        windowSize: IntSize,
        layoutDirection: LayoutDirection,
        popupContentSize: IntSize,
    ): IntOffset {
        val isLtr = layoutDirection == LayoutDirection.Ltr
        val x = if (isLtr) anchorBounds.left + start else anchorBounds.right - start - popupContentSize.width
        val above = anchorBounds.top - popupContentSize.height
        val isAbove = anchorBounds.bottom + popupContentSize.height > windowSize.height - margin && above >= margin
        val y = if (isAbove) above else anchorBounds.bottom
        transformOrigin = TransformOrigin(if (isLtr) 0f else 1f, if (isAbove) 1f else 0f)
        return IntOffset(
            x.within(windowSize.width - popupContentSize.width),
            y.within(maxOf(height, windowSize.height) - popupContentSize.height),
        )
    }

    /** Between the margins if the menu leaves room for them, otherwise at the start of the window. */
    private fun Int.within(room: Int): Int = if (room < 2 * margin) 0 else coerceIn(margin, room - margin)
}
