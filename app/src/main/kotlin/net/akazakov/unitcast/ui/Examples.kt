package net.akazakov.unitcast.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement.spacedBy
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import net.akazakov.unitcast.data.HistoryEntry

/** The most of a row that the query may take. The rest is enough for an amount with its unit. */
private const val QUERY_SHARE = 0.6f

/** What an empty field can be filled with: as many of the [examples] as fit, the first ones first. */
@Composable
internal fun Examples(examples: List<HistoryEntry>, onClick: (HistoryEntry) -> Unit, modifier: Modifier = Modifier) {
    BoxWithConstraints(modifier) {
        val rows = (maxHeight / rowHeight()).toInt()
        val queryWidth = maxWidth * QUERY_SHARE
        Column {
            examples.take(rows).forEach { example -> ExampleRow(example, queryWidth) { onClick(example) } }
        }
    }
}

/**
 * Looks like a row of the history, but nothing is cut off. The query takes the width that it needs, up to
 * [queryWidth], and the answer shrinks to fit into the rest.
 */
@Composable
private fun ExampleRow(example: HistoryEntry, queryWidth: Dp, onClick: () -> Unit) {
    Row(
        Modifier
            .testTag(Tags.EXAMPLE)
            .fillMaxWidth()
            .clickable(role = Role.Button, onClick = onClick)
            .height(rowHeight())
            .padding(horizontal = 20.dp),
        spacedBy(12.dp),
        Alignment.CenterVertically,
    ) {
        val style = MaterialTheme.typography.bodyLarge
        // With a large font, the row is high enough for two lines.
        val lines = if (rowHeight() > SmallestRow) 2 else 1
        FittingText(AnnotatedString(example.text), style, Modifier.widthIn(max = queryWidth), lines)
        FittingText(
            AnnotatedString(example.answer),
            style.copy(color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.End),
            Modifier.weight(1f),
            lines,
        )
    }
}
