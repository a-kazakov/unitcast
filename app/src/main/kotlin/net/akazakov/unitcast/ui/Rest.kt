package net.akazakov.unitcast.ui

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement.spacedBy
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.FilterChip
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import net.akazakov.unitcast.data.HistoryEntry
import net.akazakov.unitcast.parser.core.AmbiguousWord
import net.akazakov.unitcast.parser.core.catalog.UnitReading

/** The keys are shown only if at least this many alternative answers still fit. */
private const val OPTIONS_BEFORE_KEYS = 5

/** The history follows the answers only if it can show this many rows. */
private const val LEAST_HISTORY_ROWS = 2

/** Everything below the main answer: as many alternative answers as fit, then the history, then the keys. */
@Composable
internal fun Rest(
    state: ScreenState,
    word: AmbiguousWord?,
    copy: CopyState,
    actions: RestActions,
    modifier: Modifier = Modifier,
    showsHistory: Boolean = true,
    offersKeys: Boolean = true,
) {
    BoxWithConstraints(modifier) {
        val row = rowHeight()
        val hasKeys = offersKeys && wholeRows(maxHeight - KeysHeight, row) >= OPTIONS_BEFORE_KEYS
        val hasReadings = word != null && maxHeight >= ReadingsHeight
        val height = maxHeight - (if (hasReadings) ReadingsHeight else 0.dp) - (if (hasKeys) KeysHeight else 0.dp)
        val options = state.result?.answers.orEmpty().drop(1).take(wholeRows(height, row))
        val left = height - (row + ListItemDefaults.SegmentedGap) * options.size
        Column {
            if (word != null && hasReadings) Readings(word, actions.onReadingClick)
            Column(verticalArrangement = spacedBy(ListItemDefaults.SegmentedGap)) {
                options.forEachIndexed { index, answer ->
                    AnswerRow(answer, Position(index, options.size), state.problem != null, copy)
                }
            }
            Column(Modifier.weight(1f)) {
                if (showsHistory && left >= row * (LEAST_HISTORY_ROWS + 1)) {
                    History(state.history, actions.onHistoryClick, actions.onClearHistory)
                }
            }
            if (hasKeys) Keys(actions.onKeyClick, Modifier.fillMaxWidth().height(KeysHeight))
        }
    }
}

internal class RestActions(
    val onReadingClick: (UnitReading) -> Unit,
    val onHistoryClick: (HistoryEntry) -> Unit,
    val onClearHistory: () -> Unit,
    val onKeyClick: (String) -> Unit,
)

internal val ReadingsHeight = 52.dp

/** The meanings that the tapped [word] can have in this query. */
@Composable
private fun Readings(word: AmbiguousWord, onClick: (UnitReading) -> Unit, modifier: Modifier = Modifier) {
    Row(
        modifier.height(ReadingsHeight).horizontalScroll(rememberScrollState()),
        spacedBy(8.dp),
        Alignment.CenterVertically,
    ) {
        word.options.forEach { reading ->
            FilterChip(
                selected = reading == word.selected,
                onClick = { onClick(reading) },
                label = { Text(reading.words()) },
                modifier = Modifier.testTag(Tags.READING),
            )
        }
    }
}
