package net.akazakov.unitcast.ui

import androidx.annotation.StringRes
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Arrangement.spacedBy
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.ListItemColors
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import net.akazakov.unitcast.R
import net.akazakov.unitcast.ui.theme.inPosterFont
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

private const val TURN_MILLIS = 1_000

/**
 * The active languages, which the user can change, facts about the app, and the way to the page about it. A long press
 * on the model of the device is [onAttempts].
 */
@Composable
internal fun SettingsScreen(
    state: SettingsState?,
    onLanguagesChange: (List<String>) -> Unit,
    onUpdateRates: () -> Unit,
    onUseModel: (Boolean) -> Unit,
    onDownloadModel: () -> Unit,
    onAddLanguage: () -> Unit,
    onCrashReport: () -> Unit,
    onAbout: () -> Unit,
    onAttempts: () -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    PageLayout(stringResource(R.string.settings), onBack, modifier.testTag(Tags.SETTINGS_SCREEN)) { end ->
        if (state == null) return@PageLayout
        val order = remember(onLanguagesChange) { LanguageOrder(state.languages, onLanguagesChange) }
        LaunchedEffect(order, state.languages) { order.show(state.languages) }
        val canAdd = order.languages.size < state.supported.size
        val rows = order.languages.size + if (canAdd) 1 else 0
        LazyColumn(
            Modifier.weight(1f).padding(horizontal = 16.dp),
            contentPadding = end,
            verticalArrangement = spacedBy(ListItemDefaults.SegmentedGap),
        ) {
            item { LanguagesTitle() }
            itemsIndexed(order.languages, key = { _, language -> language }) { index, language ->
                val isMoving = language == order.moving
                LanguageRow(
                    language,
                    order,
                    Position(index, rows),
                    // The others make room, and the one that moves follows the finger.
                    if (isMoving) {
                        Modifier.zIndex(1f).graphicsLayer { translationY = order.offset }
                    } else {
                        Modifier.animateItem()
                    },
                )
            }
            if (canAdd) item { AddRow(Position(rows - 1, rows), onAddLanguage) }
            item {
                Facts(
                    state,
                    onUpdateRates,
                    onCrashReport,
                    onAbout,
                    Modifier.padding(vertical = 24.dp),
                    model = { ModelRow(state, onUseModel, onDownloadModel, onAttempts, it) },
                )
            }
        }
    }
}

@Composable
private fun LanguagesTitle() {
    Column(Modifier.padding(horizontal = 4.dp, vertical = 12.dp), spacedBy(4.dp)) {
        Text(
            stringResource(R.string.languages).inPosterFont(),
            Modifier.semantics { heading() },
            color = MaterialTheme.colorScheme.primary,
            style = MaterialTheme.typography.titleMediumEmphasized,
        )
        Text(
            stringResource(R.string.languages_explained),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.bodyMedium,
        )
    }
}

@Composable
private fun LanguageRow(language: String, order: LanguageOrder, position: Position, modifier: Modifier = Modifier) {
    val name = ownNameOf(language)
    val gap = with(LocalDensity.current) { ListItemDefaults.SegmentedGap.toPx() }
    // The last language can neither move nor go.
    val isOnly = order.languages.size == 1
    SegmentedListItem(
        shapes = ListItemDefaults.segmentedShapes(position.index, position.count),
        modifier = modifier
            .testTag(Tags.LANGUAGE)
            .onSizeChanged { order.step = it.height + gap }
            .movable(position.index, order),
        leadingContent = if (isOnly) null else ({ Handle(language, order) }),
        trailingContent = {
            if (!isOnly) {
                IconButton({ order.remove(language) }) {
                    Icon(painterResource(R.drawable.ic_close), stringResource(R.string.remove_language, name))
                }
            }
        },
        colors = rowColors(),
    ) {
        // All rows have the same height, so that a language can move by whole ones.
        Text(name, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** Dragged up or down. */
@Composable
private fun Handle(language: String, order: LanguageOrder) {
    val snap = MaterialTheme.motionScheme.fastSpatialSpec<Float>()
    Box(
        Modifier
            .testTag(Tags.HANDLE)
            .size(48.dp)
            .draggable(
                rememberDraggableState { order.drag(language, it) },
                Orientation.Vertical,
                startDragImmediately = true,
                onDragStopped = { order.drop(snap) },
            ),
        Alignment.Center,
    ) {
        Icon(painterResource(R.drawable.ic_drag), contentDescription = null)
    }
}

/** What TalkBack offers instead of the handle. */
@Composable
private fun Modifier.movable(index: Int, order: LanguageOrder): Modifier {
    val up = stringResource(R.string.move_up)
    val down = stringResource(R.string.move_down)
    return semantics {
        customActions = listOfNotNull(
            CustomAccessibilityAction(up) { order.move(index, index - 1) }.takeIf { index > 0 },
            CustomAccessibilityAction(down) { order.move(index, index + 1) }
                .takeIf { index < order.languages.lastIndex },
        )
    }
}

@Composable
private fun AddRow(position: Position, onClick: () -> Unit) {
    SegmentedListItem(
        onClick,
        ListItemDefaults.segmentedShapes(position.index, position.count),
        leadingContent = {
            Box(Modifier.size(48.dp), Alignment.Center) { Icon(painterResource(R.drawable.ic_add), null) }
        },
        colors = rowColors(),
    ) {
        Text(stringResource(R.string.add_language))
    }
}

/** Facts, of which only the exchange rates can be updated, the [model], and the ways to the other pages. */
@Composable
private fun Facts(
    state: SettingsState,
    onUpdateRates: () -> Unit,
    onCrashReport: () -> Unit,
    onAbout: () -> Unit,
    modifier: Modifier = Modifier,
    model: @Composable (Position) -> Unit,
) {
    val rows = if (state.crashTime == null) 4 else 5
    Column(modifier, spacedBy(ListItemDefaults.SegmentedGap)) {
        Fact(
            R.string.exchange_rates,
            longDate(state.ratesDate, stringResource(R.string.language)),
            Position(0, rows),
            trailingContent = { UpdateButton(state.isUpdatingRates, onUpdateRates) },
        )
        model(Position(1, rows))
        Fact(R.string.version, state.version, Position(2, rows))
        if (state.crashTime != null) {
            CrashReportRow(state.crashTime, onCrashReport, Position(3, rows))
        }
        SegmentedListItem(
            onAbout,
            ListItemDefaults.segmentedShapes(rows - 1, rows),
            colors = rowColors(),
        ) {
            Text(stringResource(R.string.about))
        }
    }
}

@Composable
private fun Fact(
    @StringRes name: Int,
    value: String,
    position: Position,
    modifier: Modifier = Modifier,
    trailingContent: (@Composable () -> Unit)? = null,
) {
    SegmentedListItem(
        ListItemDefaults.segmentedShapes(position.index, position.count),
        modifier.semantics(mergeDescendants = true) {},
        trailingContent = trailingContent,
        supportingContent = { Text(value) },
        colors = rowColors(),
    ) {
        Text(stringResource(name))
    }
}

/** Its icon turns while the rates are downloaded, and TalkBack says that it is disabled. */
@Composable
private fun UpdateButton(isUpdating: Boolean, onClick: () -> Unit) {
    val turn = if (isUpdating) {
        val endless = rememberInfiniteTransition()
        endless.animateFloat(0f, 360f, infiniteRepeatable(tween(TURN_MILLIS, easing = LinearEasing)))
    } else {
        null
    }
    IconButton(
        onClick,
        enabled = !isUpdating,
        // The turning icon stays as visible as the resting one.
        colors = IconButtonDefaults.iconButtonColors(disabledContentColor = LocalContentColor.current),
    ) {
        Icon(
            painterResource(R.drawable.ic_refresh),
            stringResource(R.string.update_rates),
            Modifier.graphicsLayer { rotationZ = turn?.value ?: 0f },
        )
    }
}

@Composable
internal fun rowColors(): ListItemColors =
    ListItemDefaults.segmentedColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)

private fun longDate(date: LocalDate, language: String): String {
    val locale = formatLocaleOf(language)
    return DateTimeFormatter.ofLocalizedDate(FormatStyle.LONG).withLocale(locale).format(date)
}
