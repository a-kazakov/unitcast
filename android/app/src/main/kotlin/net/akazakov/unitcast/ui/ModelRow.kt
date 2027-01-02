package net.akazakov.unitcast.ui

import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItemColors
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.onLongClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import net.akazakov.unitcast.R
import net.akazakov.unitcast.model.LocalModel.Status

/** Whether the device has a model. The user can switch it off, or let the system download it. */
@Composable
internal fun ModelRow(
    state: SettingsState,
    onUse: (Boolean) -> Unit,
    onDownload: () -> Unit,
    onAttempts: () -> Unit,
    position: Position,
    modifier: Modifier = Modifier,
) {
    val shapes = ListItemDefaults.segmentedShapes(position.index, position.count)
    val row = modifier.testTag(Tags.MODEL)
    val supporting = @Composable { Text(state.model?.message().orEmpty()) }
    val attempts = stringResource(R.string.show_attempts)
    val title = @Composable { Text(stringResource(R.string.on_device_model)) }
    when (state.model) {
        Status.Available, Status.Downloading -> SegmentedListItem(
            checked = state.usesModel,
            onCheckedChange = onUse,
            shapes.copy(selectedShape = shapes.shape),
            row,
            trailingContent = { Switch(state.usesModel, onCheckedChange = null) },
            supportingContent = supporting,
            onLongClick = onAttempts,
            onLongClickLabel = attempts,
            colors = quietColors(),
            content = title,
        )

        Status.Downloadable -> SegmentedListItem(
            onDownload,
            shapes,
            row,
            trailingContent = {
                // In line with the button above it.
                Box(Modifier.size(48.dp), Alignment.Center) {
                    Icon(painterResource(R.drawable.ic_download), stringResource(R.string.download_model))
                }
            },
            supportingContent = supporting,
            onLongClick = onAttempts,
            onLongClickLabel = attempts,
            colors = rowColors(),
            content = title,
        )

        Status.Unavailable, is Status.Failed, null -> SegmentedListItem(
            shapes,
            row.semantics(mergeDescendants = true) {
                // The row does nothing else, so it is no button.
                onLongClick(attempts) {
                    onAttempts()
                    true
                }
            }.pointerInput(onAttempts) {
                detectTapGestures(onLongPress = { onAttempts() })
            },
            supportingContent = supporting,
            colors = rowColors(),
            content = title,
        )
    }
}

/** The switch alone says that it is on. */
@Composable
private fun quietColors(): ListItemColors = with(MaterialTheme.colorScheme) {
    ListItemDefaults.segmentedColors(
        containerColor = surfaceContainer,
        selectedContainerColor = surfaceContainer,
        selectedContentColor = onSurface,
        selectedSupportingContentColor = onSurfaceVariant,
    )
}

@Composable
private fun Status.message(): String = when (this) {
    Status.Available -> stringResource(R.string.model_available)
    Status.Downloadable -> stringResource(R.string.model_not_downloaded)
    Status.Downloading -> stringResource(R.string.model_downloading)
    Status.Unavailable -> stringResource(R.string.model_unavailable)
    is Status.Failed -> stringResource(R.string.model_not_started, cause)
}
