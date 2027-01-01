package net.akazakov.unitcast.ui

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Box
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import net.akazakov.unitcast.R
import net.akazakov.unitcast.ui.theme.inPosterFont

private const val PAGES = 2

/** The buttons for the history and the settings. In a [compact][isCompact] window, both are in one menu. */
@Composable
internal fun PageButtons(
    isCompact: Boolean,
    guard: MenuGuard,
    onHistoryClick: () -> Unit,
    onSettingsClick: () -> Unit,
) {
    if (isCompact) {
        PageMenu(guard, onHistoryClick, onSettingsClick)
    } else {
        Action(R.drawable.ic_history, R.string.history, onHistoryClick)
        Action(R.drawable.ic_settings, R.string.settings, onSettingsClick)
    }
}

@Composable
internal fun Action(@DrawableRes icon: Int, @StringRes name: Int, onClick: () -> Unit, modifier: Modifier = Modifier) {
    IconButton(onClick, modifier) { Icon(painterResource(icon), stringResource(name)) }
}

/** The state of the menu leaves with its button, so the menu is closed when the window gets narrow again. */
@Composable
private fun PageMenu(guard: MenuGuard, onHistoryClick: () -> Unit, onSettingsClick: () -> Unit) {
    val menu = remember(guard) { MenuState(guard) }
    Box {
        Action(R.drawable.ic_more, R.string.more_options, menu::onClick, Modifier.opens(menu))
        if (menu.isOpen) {
            OpenMenu(menu) {
                PageItem(0, R.drawable.ic_history, R.string.history) {
                    menu.close()
                    onHistoryClick()
                }
                PageItem(1, R.drawable.ic_settings, R.string.settings) {
                    menu.close()
                    onSettingsClick()
                }
            }
        }
    }
}

@Composable
private fun PageItem(index: Int, @DrawableRes icon: Int, @StringRes name: Int, onClick: () -> Unit) {
    DropdownMenuItem(
        onClick = onClick,
        text = { Text(stringResource(name).inPosterFont(), style = MaterialTheme.typography.titleMedium) },
        shape = MenuDefaults.itemShape(index, PAGES).shape,
        modifier = Modifier.testTag(Tags.PAGE),
        leadingIcon = { Icon(painterResource(icon), contentDescription = null) },
    )
}
