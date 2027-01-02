package net.akazakov.unitcast.ui

import android.view.WindowManager.LayoutParams.SOFT_INPUT_MASK_STATE
import android.view.WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN
import android.view.WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE
import androidx.activity.compose.LocalActivity
import androidx.compose.animation.core.SeekableTransitionState
import androidx.compose.foundation.layout.Arrangement.spacedBy
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.navigationevent.NavigationEventInfo
import androidx.navigationevent.NavigationEventTransitionState
import androidx.navigationevent.compose.NavigationBackHandler
import androidx.navigationevent.compose.rememberNavigationEventState
import net.akazakov.unitcast.R
import net.akazakov.unitcast.ui.theme.inPosterFont

/** What fills the window. Back leads to the [parent]. A page that [has a field][hasField] is there for typing. */
internal enum class Page(val parent: Page?, val hasField: Boolean = false) {
    Main(null, hasField = true),
    History(Main),
    Settings(Main),
    AddLanguage(Settings, hasField = true),
    CrashReport(Settings),
    About(Settings),

    /** For those who look for the reason why the model did not help. A long press in the settings leads to it. */
    Attempts(Settings),
}

/**
 * Lets Android open the keyboard together with the window if the [page] has a field, and close it if not. Before
 * Android 9 it would otherwise cover pages without a field, for example after the user closes the list of apps or edits
 * the name of a file, and consume the next back key.
 */
@Composable
internal fun KeyboardWithWindow(page: Page) {
    val window = LocalActivity.current?.window ?: return
    val state = if (page.hasField) SOFT_INPUT_STATE_ALWAYS_VISIBLE else SOFT_INPUT_STATE_ALWAYS_HIDDEN
    SideEffect {
        window.setSoftInputMode(window.attributes.softInputMode and SOFT_INPUT_MASK_STATE.inv() or state)
    }
}

/** Follows the [page], and the finger during a gesture that goes back from it. */
@Composable
internal fun pageTransition(page: Page, onBack: (Page) -> Unit): SeekableTransitionState<Page> {
    val transition = remember { SeekableTransitionState(page) }
    val back = rememberNavigationEventState(NavigationEventInfo.None)
    val parent = page.parent
    NavigationBackHandler(back, isBackEnabled = parent != null) { parent?.let(onBack) }
    val gesture = back.transitionState as? NavigationEventTransitionState.InProgress
    if (gesture != null && parent != null) {
        val progress = gesture.latestEvent.progress
        LaunchedEffect(progress) { transition.seekTo(progress, targetState = parent) }
    } else {
        LaunchedEffect(page) { transition.animateTo(page) }
    }
    return transition
}

/**
 * A page on top of the main screen: an arrow back, the [title], an [action] at the end of its line, and the [content],
 * whose list gets a padding that lets it scroll behind the lower bar and end above it.
 */
@Composable
internal fun PageLayout(
    title: String,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    action: @Composable () -> Unit = {},
    content: @Composable ColumnScope.(PaddingValues) -> Unit,
) {
    Surface(modifier.fillMaxSize()) {
        val sides = WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Top)
        Box(Modifier.windowInsetsPadding(sides), contentAlignment = Alignment.TopCenter) {
            Column(Modifier.widthIn(max = WidestColumn)) {
                Row(Modifier.padding(horizontal = 4.dp), spacedBy(4.dp), Alignment.CenterVertically) {
                    IconButton(onBack) { Icon(painterResource(R.drawable.ic_back), stringResource(R.string.back)) }
                    Text(
                        title.inPosterFont(),
                        Modifier.weight(1f).semantics { heading() },
                        style = MaterialTheme.typography.headlineSmallEmphasized,
                    )
                    action()
                }
                content(WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom).asPaddingValues())
            }
        }
    }
}
