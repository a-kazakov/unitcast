package net.akazakov.unitcast.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement.spacedBy
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import net.akazakov.unitcast.R
import net.akazakov.unitcast.data.HistoryEntry

/**
 * The screen of earlier queries, latest first. A tap puts one back into the field. For a few seconds after [onClear],
 * the user can call what it returns, which brings the entries back.
 */
@Composable
internal fun HistoryScreen(
    entries: List<HistoryEntry>,
    onClick: (HistoryEntry) -> Unit,
    onClear: () -> () -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val cleared = stringResource(R.string.history_cleared)
    val undo = stringResource(R.string.undo)
    Surface(modifier.testTag(Tags.HISTORY_SCREEN).fillMaxSize()) {
        val bars = WindowInsets.safeDrawing
        val sides = bars.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Top)
        Box(Modifier.windowInsetsPadding(sides), contentAlignment = Alignment.TopCenter) {
            Column(Modifier.widthIn(max = WidestColumn)) {
                Row(Modifier.padding(horizontal = 4.dp), spacedBy(4.dp), Alignment.CenterVertically) {
                    IconButton(onBack) { Icon(painterResource(R.drawable.ic_back), stringResource(R.string.back)) }
                    Text(
                        stringResource(R.string.history),
                        Modifier.weight(1f).semantics { heading() },
                        style = MaterialTheme.typography.titleLarge,
                    )
                    if (entries.isNotEmpty()) {
                        val onClick: () -> Unit = {
                            val restore = onClear()
                            scope.launch {
                                val result = snackbar.showSnackbar(cleared, undo, duration = SnackbarDuration.Long)
                                if (result == SnackbarResult.ActionPerformed) restore()
                            }
                        }
                        TextButton(onClick) { Text(stringResource(R.string.clear_history)) }
                    }
                }
                if (entries.isEmpty()) {
                    Text(
                        stringResource(R.string.no_history),
                        Modifier.padding(20.dp),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                // The rows scroll behind the lower bar, and the last one ends above it.
                val end = bars.only(WindowInsetsSides.Bottom).asPaddingValues()
                LazyColumn(Modifier.weight(1f), contentPadding = end) {
                    items(entries) { entry -> HistoryRow(entry) { onClick(entry) } }
                }
            }
            SnackbarHost(
                snackbar,
                Modifier.align(Alignment.BottomCenter)
                    .windowInsetsPadding(bars.only(WindowInsetsSides.Bottom)),
            )
        }
    }
}

@Composable
private fun HistoryRow(entry: HistoryEntry, onClick: () -> Unit) {
    TwoTexts(
        Modifier
            .testTag(Tags.HISTORY)
            .fillMaxWidth()
            .clickable(onClickLabel = stringResource(R.string.use_again), onClick = onClick)
            .heightIn(min = rowHeight())
            .padding(horizontal = 20.dp),
    ) {
        Text(
            entry.text,
            overflow = TextOverflow.Ellipsis,
            maxLines = 1,
            style = MaterialTheme.typography.bodyLarge.directedAs(entry.text),
        )
        Text(
            ShownText(entry.answer).text,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            overflow = TextOverflow.Ellipsis,
            maxLines = 1,
            style = MaterialTheme.typography.bodyLarge.directedAs(entry.answer),
        )
    }
}

/**
 * Two texts at the ends of a row. The shorter one stays whole if it takes at most half; the other one gets the rest.
 */
@Composable
private fun TwoTexts(modifier: Modifier = Modifier, texts: @Composable () -> Unit) = Layout(texts, modifier) {
        both,
        space,
    ->
    val width = maxOf(0, space.maxWidth - 12.dp.roundToPx())
    val (firstWidth, lastWidth) = both.map { it.maxIntrinsicWidth(space.maxHeight) }
    val share = firstWidth.coerceAtMost(maxOf(width / 2, width - lastWidth))
    val first = both[0].measure(Constraints(maxWidth = share))
    val last = both[1].measure(Constraints(maxWidth = width - share))
    val height = maxOf(space.minHeight, first.height, last.height)
    layout(space.maxWidth, height) {
        first.placeRelative(0, (height - first.height) / 2)
        last.placeRelative(space.maxWidth - last.width, (height - last.height) / 2)
    }
}
