package net.akazakov.unitcast.ui

import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag

/**
 * Everything below or next to the main answer: as many alternative answers as fit, or, if they are for different
 * meanings of the query, all of them in a list that scrolls.
 */
@Composable
internal fun Rest(state: ScreenState, copy: CopyState, modifier: Modifier = Modifier) {
    val result = state.result ?: return
    BoxWithConstraints(modifier) {
        val others = result.answers.drop(1)
        val options = if (result.hasManyTargets) others else others.take(wholeRows(maxHeight, rowHeight()))
        val lines = answerTable(options, maxWidth - RowMargins)
        // Another query starts at the top of its list.
        key(result.text) {
            LazyColumn(
                Modifier.testTag(Tags.OPTIONS),
                userScrollEnabled = result.hasManyTargets,
            ) {
                itemsIndexed(options) { index, answer ->
                    AnswerRow(answer, lines[index], state.isStale, copy)
                }
            }
        }
    }
}
