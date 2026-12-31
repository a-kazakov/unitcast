package net.akazakov.unitcast.ui

import android.os.SystemClock
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DropdownMenuGroup
import androidx.compose.material3.DropdownMenuPopup
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuGroupShapes
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.PopupProperties
import androidx.navigationevent.NavigationEventInfo
import androidx.navigationevent.compose.NavigationBackHandler
import androidx.navigationevent.compose.rememberNavigationEventState

private val MenuMargin = 8.dp

/**
 * Whether a menu is open. It closes on any touch outside, and such a touch does nothing else on the buttons that
 * [close the menu][closes].
 */
@Stable
internal class MenuState {
    var isOpen by mutableStateOf(false)
        private set

    /** The start of the last touch on a button. A click without a touch comes from TalkBack or a keyboard. */
    private var touchedAt = Long.MAX_VALUE
    private var dismissedAt = 0L

    fun open() {
        isOpen = true
        touchedAt = Long.MAX_VALUE
    }

    fun close() {
        isOpen = false
    }

    /** A touch outside or the back gesture closes the menu. */
    fun dismiss() {
        close()
        dismissedAt = SystemClock.uptimeMillis()
    }

    /** A button says that a touch on it has started. */
    fun touch(at: Long) {
        touchedAt = at
    }

    /** Whether the click that a button has just got began with the touch that closed the menu. */
    fun isClosedByClick(): Boolean {
        val isClosed = dismissedAt >= touchedAt
        touchedAt = Long.MAX_VALUE
        return isClosed
    }
}

/** For a button that must ignore the click that closes the [menu]. */
internal fun Modifier.closes(menu: MenuState): Modifier = pointerInput(menu) {
    awaitEachGesture { menu.touch(awaitFirstDown(requireUnconsumed = false).uptimeMillis) }
}

/**
 * An open menu at the element around it. A menu that takes the focus would close the keyboard. This one is drawn above
 * it
 * and closes on any other tap.
 */
@Composable
internal fun OpenMenu(onDismiss: () -> Unit, start: Dp = 0.dp, items: @Composable ColumnScope.() -> Unit) {
    NavigationBackHandler(rememberNavigationEventState(NavigationEventInfo.None), onBackCompleted = onDismiss)
    val height = LocalWindowInfo.current.containerSize.height
    val density = LocalDensity.current
    val position = remember(height, density, start) {
        with(density) { MenuPosition(height, start.roundToPx(), margin = MenuMargin.roundToPx()) }
    }
    DropdownMenuPopup(
        expanded = true,
        onDismiss,
        popupPositionProvider = position,
        properties = PopupProperties(focusable = false),
    ) {
        val shape = MaterialTheme.shapes.large
        DropdownMenuGroup(
            MenuGroupShapes(shape, shape),
            Modifier.verticalScroll(rememberScrollState()),
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            contentPadding = PaddingValues(vertical = MenuMargin),
            content = items,
        )
    }
}
