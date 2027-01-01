package net.akazakov.unitcast.ui

import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DropdownMenuGroup
import androidx.compose.material3.DropdownMenuPopup
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuGroupShapes
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.semantics.collapse
import androidx.compose.ui.semantics.expand
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.PopupProperties
import androidx.navigationevent.NavigationEventInfo
import androidx.navigationevent.compose.NavigationBackHandler
import androidx.navigationevent.compose.rememberNavigationEventState

private val MenuMargin = 8.dp

/** Whether a menu is open. The [guard] is the one of its screen. */
@Stable
internal class MenuState(val guard: MenuGuard) {
    var isOpen by mutableStateOf(false)
        private set

    fun open() {
        isOpen = true
    }

    fun close() {
        isOpen = false
    }

    /** A click on the button of the menu. */
    fun onClick() {
        isOpen = !isOpen
    }
}

/** For the button of a [menu], which calls [MenuState.onClick]. TalkBack says whether the menu is open. */
internal fun Modifier.opens(menu: MenuState, enabled: Boolean = true): Modifier = semantics {
    if (menu.isOpen && enabled) {
        collapse {
            menu.close()
            true
        }
    } else if (enabled) {
        expand {
            menu.open()
            true
        }
    }
}

/**
 * The open [menu] at the element around it. A menu that takes the focus would close the keyboard. This one lies above
 * it and closes on any other tap, which [does nothing else][guardedBy]. Only a menu that is opened with the keys of a
 * physical keyboard takes the focus, so that they reach its items.
 */
@Composable
internal fun OpenMenu(menu: MenuState, start: Dp = 0.dp, items: @Composable ColumnScope.() -> Unit) {
    NavigationBackHandler(rememberNavigationEventState(NavigationEventInfo.None), onBackCompleted = menu::close)
    DisposableEffect(menu) {
        menu.guard.onOpen(menu)
        onDispose { menu.guard.onLeave(menu) }
    }
    val inputMode = LocalInputModeManager.current
    val isFocusable = remember(menu) { inputMode.inputMode == InputMode.Keyboard }
    val height = LocalWindowInfo.current.containerSize.height
    val density = LocalDensity.current
    val position = remember(height, density, start) {
        with(density) { MenuPosition(height, start.roundToPx(), margin = MenuMargin.roundToPx()) }
    }
    DropdownMenuPopup(
        expanded = true,
        onDismissRequest = {
            menu.guard.onTouchOutside()
            menu.close()
        },
        popupPositionProvider = position,
        properties = PopupProperties(focusable = isFocusable),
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
