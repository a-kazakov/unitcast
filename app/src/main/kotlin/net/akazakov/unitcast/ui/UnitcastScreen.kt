package net.akazakov.unitcast.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.SeekableTransitionState
import androidx.compose.animation.core.rememberTransition
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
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
import androidx.compose.runtime.saveable.rememberSaveable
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
import androidx.navigationevent.NavigationEventTransitionState
import androidx.navigationevent.compose.NavigationBackHandler
import androidx.navigationevent.compose.rememberNavigationEventState
import net.akazakov.unitcast.calculation.PickedReading
import net.akazakov.unitcast.data.HistoryEntry
import net.akazakov.unitcast.engine.ShownAnswer

/** The app, connected to its [viewModel]. */
@Composable
fun UnitcastScreen(viewModel: UnitcastViewModel, modifier: Modifier = Modifier) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val field = rememberTextFieldState()
    LaunchedEffect(field, viewModel) {
        snapshotFlow { field.text.toString() }.collect(viewModel::onTextChange)
    }
    LifecycleStartEffect(viewModel) {
        viewModel.onStart()
        onStopOrDispose { viewModel.onStop() }
    }
    val actions = remember(viewModel) {
        ScreenActions(
            viewModel::onDone,
            viewModel::record,
            viewModel::onCopy,
            viewModel::onPick,
            viewModel::record,
            viewModel::onOpen,
            { viewModel.onOpen(HistoryEntry(it, answer = ""), isExample = true) },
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
    val onShowHistory: () -> Unit = {},
    val onOpen: (HistoryEntry) -> Unit = {},
    val onExample: (String) -> Unit = {},
    val onClearHistory: () -> Unit = {},
)

/** The app without its view model: the main screen, and the history on top of it. */
@Composable
internal fun UnitcastContent(
    state: ScreenState,
    field: TextFieldState,
    actions: ScreenActions,
    modifier: Modifier = Modifier,
) {
    var showsHistory by rememberSaveable { mutableStateOf(false) }
    val transition = rememberTransition(historyTransition(showsHistory) { showsHistory = false })
    transition.AnimatedContent(
        modifier.fillMaxSize(),
        transitionSpec = { fadeIn() togetherWith fadeOut() + scaleOut(targetScale = 0.9f) },
    ) { isHistory ->
        if (isHistory) {
            HistoryScreen(
                state.history,
                onClick = { entry ->
                    actions.onOpen(entry)
                    field.setTextAndPlaceCursorAtEnd(entry.text)
                    showsHistory = false
                },
                actions.onClearHistory,
                onBack = { showsHistory = false },
            )
        } else {
            MainScreen(
                state,
                field,
                actions,
                onHistoryClick = {
                    actions.onShowHistory()
                    showsHistory = true
                },
                isActive = !showsHistory,
            )
        }
    }
}

/** Follows [showsHistory], and the finger during a gesture that goes back from the history. */
@Composable
private fun historyTransition(showsHistory: Boolean, onBack: () -> Unit): SeekableTransitionState<Boolean> {
    val transition = remember { SeekableTransitionState(showsHistory) }
    val back = rememberNavigationEventState(NavigationEventInfo.None)
    NavigationBackHandler(back, isBackEnabled = showsHistory, onBackCompleted = onBack)
    val gesture = back.transitionState as? NavigationEventTransitionState.InProgress
    if (gesture != null && showsHistory) {
        val progress = gesture.latestEvent.progress
        LaunchedEffect(progress) { transition.seekTo(progress, targetState = false) }
    } else {
        LaunchedEffect(showsHistory) { transition.animateTo(showsHistory) }
    }
    return transition
}

@Composable
private fun MainScreen(
    state: ScreenState,
    field: TextFieldState,
    actions: ScreenActions,
    onHistoryClick: () -> Unit,
    isActive: Boolean,
    modifier: Modifier = Modifier,
) {
    val copy = rememberCopyState(actions.onCopy)
    val focus = remember { FocusRequester() }
    Keyboard(isActive, focus)
    val isEmpty = field.text.isEmpty()
    // The state follows the field a moment later. Without a text, nothing may be left of the old one.
    val shown = if (isEmpty) state.copy(result = null, problem = null) else state
    Surface(modifier.fillMaxSize()) {
        ScreenLayout(
            field = { style ->
                QueryField(
                    field,
                    shown.problem,
                    style,
                    actions.onDone,
                    actions.onClear,
                    onHistoryClick,
                    Modifier.focusRequester(focus),
                )
            },
            parsed = { ParsedLineText(shown, actions.onPick) },
            answer = { MainAnswer(shown.result, shown.isStale, copy) },
            rest = { Rest(shown, copy) },
            examples = {
                if (isEmpty) {
                    Examples(
                        exampleQueries(),
                        onClick = { query ->
                            actions.onExample(query)
                            field.setTextAndPlaceCursorAtEnd(query)
                        },
                    )
                }
            },
            keys = { Keys(state.units, field) },
        )
    }
}

/**
 * Puts the cursor into the field and opens the keyboard each time the screen gets [active][isActive] or its window
 * does. The keyboard closes with the screen.
 */
@Composable
private fun Keyboard(isActive: Boolean, focus: FocusRequester) {
    val hasWindow = LocalWindowInfo.current.isWindowFocused
    val keyboard = LocalSoftwareKeyboardController.current
    LaunchedEffect(isActive, hasWindow) {
        if (!isActive) {
            keyboard?.hide()
        } else if (hasWindow) {
            focus.requestFocus()
            keyboard?.show()
        }
    }
}
