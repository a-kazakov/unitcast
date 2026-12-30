package net.akazakov.unitcast.ui

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigationevent.NavigationEventInfo
import androidx.navigationevent.compose.NavigationBackHandler
import androidx.navigationevent.compose.rememberNavigationEventState
import net.akazakov.unitcast.calculation.PickedReading
import net.akazakov.unitcast.data.HistoryEntry
import net.akazakov.unitcast.engine.ShownAnswer
import net.akazakov.unitcast.parser.core.AmbiguousWord

/** The only screen, connected to its [viewModel]. */
@Composable
fun UnitcastScreen(viewModel: UnitcastViewModel, modifier: Modifier = Modifier) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val field = rememberTextFieldState()
    LaunchedEffect(field, viewModel) {
        snapshotFlow { field.text.toString() }.collect(viewModel::onTextChange)
    }
    LifecycleStartEffect(viewModel) {
        viewModel.onStart()
        onStopOrDispose { viewModel.remember() }
    }
    val actions = remember(viewModel) {
        ScreenActions(
            viewModel::onDone,
            viewModel::remember,
            viewModel::onCopy,
            viewModel::onPick,
            viewModel::onOpen,
            viewModel::onClearHistory,
        )
    }
    UnitcastContent(state, field, actions, modifier)
}

internal class ScreenActions(
    val onDone: () -> Unit = {},
    val onClear: () -> Unit = {},
    val onCopy: (ShownAnswer) -> Unit = {},
    val onPick: (PickedReading) -> Unit = {},
    val onOpen: (HistoryEntry) -> Unit = {},
    val onClearHistory: () -> Unit = {},
)

/** The screen without its view model. */
@Composable
internal fun UnitcastContent(
    state: ScreenState,
    field: TextFieldState,
    actions: ScreenActions,
    modifier: Modifier = Modifier,
) {
    val copy = rememberCopyState(actions.onCopy)
    val focus = remember { FocusRequester() }
    // The word whose meanings are offered; it belongs to one result and goes away with it.
    var tapped by remember(state.result) { mutableStateOf<AmbiguousWord?>(null) }
    val word = tapped.takeIf { state.problem == null }
    KeyboardOnReturn(focus)
    NavigationBackHandler(
        rememberNavigationEventState(NavigationEventInfo.None),
        isBackEnabled = word != null,
        onBackCompleted = { tapped = null },
    )
    // Keyed by the result as well, because `tapped` is a different state for each result.
    val restActions = remember(actions, field, state.result) {
        RestActions(
            onReadingClick = { reading ->
                tapped?.let { actions.onPick(PickedReading.of(it.span, reading)) }
                tapped = null
            },
            onHistoryClick = { entry ->
                actions.onOpen(entry)
                field.setTextAndPlaceCursorAtEnd(entry.text)
            },
            onClearHistory = actions.onClearHistory,
            onKeyClick = field::type,
        )
    }
    Surface(modifier.fillMaxSize()) {
        ScreenLayout(
            field = { arrangement ->
                QueryField(
                    field,
                    state.problem,
                    fieldStyle(arrangement),
                    actions.onDone,
                    actions.onClear,
                    Modifier.focusRequester(focus),
                )
            },
            parsed = { ParsedLineText(state.result, state.problem, { tapped = if (tapped === it) null else it }) },
            answer = { MainAnswer(state.result, state.problem != null, copy) },
            rest = { arrangement ->
                Rest(
                    state,
                    word,
                    copy,
                    restActions,
                    showsHistory = arrangement != Arrangement.Wide,
                    offersKeys = arrangement != Arrangement.SideBySide,
                )
            },
            side = { History(state.history, restActions.onHistoryClick, actions.onClearHistory) },
        )
    }
}

/** Puts the cursor into the field and opens the keyboard each time the window becomes the active one. */
@Composable
private fun KeyboardOnReturn(focus: FocusRequester) {
    val isActive = LocalWindowInfo.current.isWindowFocused
    val keyboard = LocalSoftwareKeyboardController.current
    LaunchedEffect(isActive) {
        if (isActive) {
            focus.requestFocus()
            keyboard?.show()
        }
    }
}
