package net.akazakov.unitcast.ui

import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import net.akazakov.unitcast.engine.ShownAnswer

/**
 * The main answer, which takes the smallest height of this part, and the others below it in the height that is left.
 * Together they are one table. If no height is left, the main answer is alone.
 */
@Composable
internal fun Answers(state: ScreenState, copy: CopyState, modifier: Modifier = Modifier) {
    val result = state.result ?: return
    val answer = result.answers.firstOrNull() ?: return
    BoxWithConstraints(modifier) {
        val height = minHeight
        val line = maxWidth - RowMargins
        val ownLine = if (result.oldRatesDate == null) line else line - RatesMargin
        val options = result.optionsIn(maxOf(0.dp, maxHeight - height - Gap))
        val table = answerTable(mainRow(answer, height, ownLine), options, line)
        Column {
            val row = Modifier.fillMaxWidth().height(height)
            MainAnswer(answer, table, result.oldRatesDate, state.isStale, copy, row)
            if (options.isNotEmpty()) Options(result, options, table, state.isStale, copy, Modifier.padding(top = Gap))
        }
    }
}

/** The other answers next to the main one, as a table of their own. */
@Composable
internal fun Rest(state: ScreenState, copy: CopyState, modifier: Modifier = Modifier) {
    val result = state.result ?: return
    BoxWithConstraints(modifier) {
        val options = result.optionsIn(maxHeight)
        Options(result, options, answerTable(main = null, options, maxWidth - RowMargins), state.isStale, copy)
    }
}

/**
 * As many of the other answers as fit into this [height], or, if they are for different meanings of the query, all of
 * them, in a list that scrolls.
 */
@Composable
private fun Result.optionsIn(height: Dp): List<ShownAnswer> {
    val others = answers.drop(1)
    return if (hasManyTargets && height > 0.dp) others else others.take(wholeRows(height, rowHeight()))
}

@Composable
private fun Options(
    result: Result,
    options: List<ShownAnswer>,
    table: AnswerTable,
    isStale: Boolean,
    copy: CopyState,
    modifier: Modifier = Modifier,
) {
    // Another query starts at the top of its list.
    key(result.text) {
        LazyColumn(modifier.testTag(Tags.OPTIONS), userScrollEnabled = result.hasManyTargets) {
            itemsIndexed(options) { index, answer -> AnswerRow(answer, table.rows[index], isStale, copy) }
        }
    }
}
