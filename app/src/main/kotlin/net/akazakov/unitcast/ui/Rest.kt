package net.akazakov.unitcast.ui

import androidx.compose.foundation.layout.Arrangement.spacedBy
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.ListItemDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier

/** The keys are shown only if at least this many alternative answers still fit. */
private const val OPTIONS_BEFORE_KEYS = 5

/** Everything below or next to the main answer: as many alternative answers as fit, then the keys. */
@Composable
internal fun Rest(
    state: ScreenState,
    copy: CopyState,
    onKeyClick: (String) -> Unit,
    modifier: Modifier = Modifier,
    offersKeys: Boolean = true,
) {
    BoxWithConstraints(modifier) {
        val row = rowHeight()
        val hasKeys = offersKeys && wholeRows(maxHeight - KeysHeight, row) >= OPTIONS_BEFORE_KEYS
        val rows = wholeRows(if (hasKeys) maxHeight - KeysHeight else maxHeight, row)
        val options = state.result?.answers.orEmpty().drop(1).take(rows)
        Column {
            Column(verticalArrangement = spacedBy(ListItemDefaults.SegmentedGap)) {
                options.forEachIndexed { index, answer ->
                    AnswerRow(answer, Position(index, options.size), state.isStale, copy)
                }
            }
            Spacer(Modifier.weight(1f))
            if (hasKeys) Keys(onKeyClick, Modifier.fillMaxWidth().height(KeysHeight))
        }
    }
}
