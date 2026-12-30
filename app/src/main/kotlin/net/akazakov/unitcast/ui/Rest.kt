package net.akazakov.unitcast.ui

import androidx.compose.foundation.layout.Arrangement.spacedBy
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.material3.ListItemDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier

/** Everything below or next to the main answer: as many alternative answers as fit, then the keys. */
@Composable
internal fun Rest(state: ScreenState, field: TextFieldState, copy: CopyState, modifier: Modifier = Modifier) {
    BoxWithConstraints(modifier) {
        val rows = wholeRows(maxHeight - keysHeight(), rowHeight())
        val options = state.result?.answers.orEmpty().drop(1).take(rows)
        Column {
            Column(verticalArrangement = spacedBy(ListItemDefaults.SegmentedGap)) {
                options.forEachIndexed { index, answer ->
                    AnswerRow(answer, Position(index, options.size), state.isStale, copy)
                }
            }
            Spacer(Modifier.weight(1f))
            // A very short window has room for the query only.
            if (this@BoxWithConstraints.maxHeight >= keysHeight()) Keys(state.units, field, Modifier.fillMaxWidth())
        }
    }
}
