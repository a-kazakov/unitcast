package net.akazakov.unitcast.ui

import android.widget.Toast
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.rememberTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imeAnimationTarget
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import androidx.navigationevent.NavigationEventInfo
import androidx.navigationevent.compose.NavigationBackHandler
import androidx.navigationevent.compose.rememberNavigationEventState
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import net.akazakov.unitcast.R
import net.akazakov.unitcast.calculation.PickedReading
import net.akazakov.unitcast.calculation.ShownAnswer
import net.akazakov.unitcast.data.CrashReports
import net.akazakov.unitcast.data.HistoryEntry
import net.akazakov.unitcast.rates.RefreshResult

private const val FADE_OUT_MILLIS = 90
private const val FADE_IN_MILLIS = 210

/** A keyboard that is going to open begins earlier than this. */
internal const val KEYBOARD_MILLIS = 500L

/** The app, connected to its view models. */
@Composable
fun UnitcastScreen(
    viewModel: UnitcastViewModel,
    settingsViewModel: SettingsViewModel,
    crashes: CrashReports,
    modifier: Modifier = Modifier,
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val field = rememberTextFieldState()
    LaunchedEffect(field, viewModel) {
        snapshotFlow { field.text.toString() }.collect(viewModel::onTextChange)
    }
    LifecycleStartEffect(viewModel) {
        viewModel.onStart()
        onStopOrDispose { viewModel.onStop() }
    }
    val actions = remember(viewModel, settingsViewModel) {
        ScreenActions(
            viewModel::onDone,
            viewModel::record,
            viewModel::onCopy,
            viewModel::onPick,
            viewModel::record,
            viewModel::onOpen,
            { viewModel.onOpen(HistoryEntry(it, answer = ""), isExample = true) },
            viewModel::onClearHistory,
            settingsViewModel::onLanguagesChange,
            settingsViewModel::onUpdateRates,
            viewModel::onCancel,
            settingsViewModel::onUseModel,
            settingsViewModel::onDownloadModel,
        )
    }
    val updated by settingsViewModel.updated.collectAsStateWithLifecycle()
    UpdateMessage(updated, settingsViewModel::onUpdateShown)
    UnitcastContent(
        state,
        field,
        actions,
        modifier,
        // Read only while a page needs them.
        settings = { settingsViewModel.state.collectAsStateWithLifecycle().value },
        notice = { CrashNotice(crashes) },
    )
}

/** Says what an [update] of the rates has done, also if the user has left the settings since. */
@Composable
internal fun UpdateMessage(update: RefreshResult?, onShow: () -> Unit) {
    val context = LocalContext.current
    val currentOnShow by rememberUpdatedState(onShow)
    LaunchedEffect(update) {
        val message = when (update) {
            RefreshResult.Updated -> R.string.rates_updated
            RefreshResult.Fresh -> R.string.rates_unchanged
            RefreshResult.Offline -> R.string.rates_not_updated
            null -> return@LaunchedEffect
        }
        Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
        currentOnShow()
    }
}

internal class ScreenActions(
    val onDone: () -> Unit = {},
    val onClear: () -> Unit = {},
    val onCopy: (ShownAnswer) -> Unit = {},
    val onPick: (PickedReading) -> Unit = {},
    val onShowHistory: () -> Unit = {},
    val onOpen: (HistoryEntry) -> Unit = {},
    val onExample: (String) -> Unit = {},
    /** Returns what undoes it. */
    val onClearHistory: () -> () -> Unit = { {} },
    val onLanguagesChange: (List<String>) -> Unit = {},
    val onUpdateRates: () -> Unit = {},
    /** Ends the work of the model. */
    val onCancel: () -> Unit = {},
    val onUseModel: (Boolean) -> Unit = {},
    val onDownloadModel: () -> Unit = {},
)

/** The app without its view models: the main screen, and the other pages on top of it. */
@Composable
internal fun UnitcastContent(
    state: ScreenState,
    field: TextFieldState,
    actions: ScreenActions,
    modifier: Modifier = Modifier,
    settings: @Composable () -> SettingsState? = { null },
    /** Above the examples, so it is there only while the field is empty, and typing is not disturbed. */
    notice: @Composable () -> Unit = {},
) {
    var page by rememberSaveable { mutableStateOf(Page.Main) }
    val transition = rememberTransition(pageTransition(page) { page = it })
    transition.AnimatedContent(
        modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface),
        transitionSpec = {
            // One after the other: during a slow gesture, two texts on top of each other cannot be read.
            fadeIn(tween(FADE_IN_MILLIS, FADE_OUT_MILLIS, LinearOutSlowInEasing)) togetherWith
                fadeOut(tween(FADE_OUT_MILLIS)) + scaleOut(tween(FADE_OUT_MILLIS + FADE_IN_MILLIS), targetScale = 0.9f)
        },
    ) { shown ->
        when (shown) {
            Page.Main -> MainScreen(
                state,
                field,
                actions,
                onHistoryClick = {
                    actions.onShowHistory()
                    page = Page.History
                },
                onSettingsClick = { page = Page.Settings },
                isActive = page == Page.Main,
                notice,
            )

            Page.History -> HistoryScreen(
                state.history,
                onClick = { entry ->
                    actions.onOpen(entry)
                    field.setTextAndPlaceCursorAtEnd(entry.text)
                    page = Page.Main
                },
                actions.onClearHistory,
                onBack = { page = Page.Main },
            )

            Page.Settings -> SettingsScreen(
                settings(),
                actions.onLanguagesChange,
                actions.onUpdateRates,
                actions.onUseModel,
                actions.onDownloadModel,
                onAddLanguage = { page = Page.AddLanguage },
                onAbout = { page = Page.About },
                onAttempts = { page = Page.Attempts },
                onBack = { page = Page.Main },
            )

            Page.AddLanguage -> settings()?.let { current ->
                AddLanguageScreen(
                    current.supported - current.languages.toSet(),
                    onAdd = { language ->
                        actions.onLanguagesChange(current.languages + language)
                        page = Page.Settings
                    },
                    onBack = { page = Page.Settings },
                )
            }

            Page.About -> AboutScreen(onBack = { page = Page.Settings })

            Page.Attempts -> AttemptsScreen(settings()?.attempts.orEmpty(), onBack = { page = Page.Settings })
        }
    }
}

@Composable
private fun MainScreen(
    state: ScreenState,
    field: TextFieldState,
    actions: ScreenActions,
    onHistoryClick: () -> Unit,
    onSettingsClick: () -> Unit,
    isActive: Boolean,
    notice: @Composable () -> Unit,
    modifier: Modifier = Modifier,
) {
    val guard = remember { MenuGuard() }
    val copy = rememberCopyState(guard, actions.onCopy)
    val focus = remember { FocusRequester() }
    Keyboard(isActive, focus)
    val isKeyboardKnown = isKeyboardKnown()
    val isEmpty = field.text.isEmpty()
    // The state follows the field a moment later. Without a text, nothing may be left of the old one.
    val shown = if (isEmpty) state.copy(result = null, problem = null, isAsking = false) else state
    if (shown.isAsking && isActive) BackCancels(guard, actions.onCancel)
    Surface(modifier.fillMaxSize().guardedBy(guard)) {
        ScreenLayout(
            field = { style, isCompact ->
                QueryField(
                    field,
                    shown.problem,
                    style,
                    isCompact,
                    guard,
                    actions.onDone,
                    actions.onClear,
                    onHistoryClick,
                    onSettingsClick,
                    Modifier.focusRequester(focus),
                )
            },
            parsed = { ParsedLineText(shown, guard, actions.onPick) },
            answers = { isAlone -> Answers(shown, copy, isAlone) },
            rest = { Rest(shown, copy) },
            examples = {
                if (isEmpty) {
                    Column {
                        notice()
                        if (state.examples != null && isKeyboardKnown) {
                            Examples(
                                state.examples,
                                onClick = { query ->
                                    actions.onExample(query)
                                    field.setTextAndPlaceCursorAtEnd(query)
                                },
                                Modifier.weight(1f),
                            )
                        }
                    }
                }
            },
            keys = { Keys(state.units, field) },
            // No unit may follow such a query.
            coversKeys = shown.result?.hasManyTargets == true && state.units.isNullOrEmpty(),
        )
    }
}

/** While this is there, Back does [onCancel], and the keyboard stays. */
@Composable
private fun BackCancels(guard: MenuGuard, onCancel: () -> Unit) {
    NavigationBackHandler(rememberNavigationEventState(NavigationEventInfo.None), onBackCompleted = onCancel)
    DisposableEffect(guard, onCancel) {
        guard.cancel = onCancel
        onDispose { guard.cancel = null }
    }
}

/**
 * Whether the keyboard has begun to open since the screen is there, or has had the time for it. Examples that are there
 * earlier would change their places for the keyboard.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun isKeyboardKnown(): Boolean {
    val keyboard = WindowInsets.imeAnimationTarget
    val density = LocalDensity.current
    var isKnown by remember { mutableStateOf(false) }
    LaunchedEffect(keyboard, density) {
        withTimeoutOrNull(KEYBOARD_MILLIS) { snapshotFlow { keyboard.getBottom(density) }.first { it > 0 } }
        isKnown = true
    }
    return isKnown
}

/**
 * Puts the cursor into the field and opens the keyboard each time the screen gets [active][isActive] or the user comes
 * back to the app. The keyboard closes with the screen.
 *
 * A window also loses the focus for a moment when it turns. That does not count, so a keyboard that the user has closed
 * stays closed.
 */
@Composable
private fun Keyboard(isActive: Boolean, focus: FocusRequester) {
    val window = LocalWindowInfo.current
    val keyboard = LocalSoftwareKeyboardController.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(isActive, lifecycle) {
        if (!isActive) {
            keyboard?.hide()
        } else {
            lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
                // The system opens it only for the window that has the focus.
                snapshotFlow { window.isWindowFocused }.first { it }
                focus.requestFocus()
                keyboard?.show()
            }
        }
    }
}
