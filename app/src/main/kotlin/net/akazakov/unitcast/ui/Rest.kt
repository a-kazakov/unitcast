package net.akazakov.unitcast.ui

import androidx.compose.foundation.layout.Arrangement.spacedBy
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.ListItemDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier

/** Everything below or next to the main answer: as many alternative answers as fit. */
@Composable
internal fun Rest(state: ScreenState, copy: CopyState, modifier: Modifier = Modifier) {
    BoxWithConstraints(modifier) {
        val options = state.result?.answers.orEmpty().drop(1).take(wholeRows(maxHeight, rowHeight()))
        Column(verticalArrangement = spacedBy(ListItemDefaults.SegmentedGap)) {
            options.forEachIndexed { index, answer ->
                AnswerRow(answer, Position(index, options.size), state.isStale, copy)
            }
        }
    }
}
