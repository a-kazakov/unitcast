package net.akazakov.unitcast.ui

import android.content.res.Configuration
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringArrayResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import net.akazakov.unitcast.R
import net.akazakov.unitcast.ui.theme.inPosterFont
import java.util.Locale

/** The explanation is there only above at least this many queries. */
private const val FEWEST_QUERIES = 2

private val ParagraphPadding = 8.dp

/**
 * What an empty field can be filled with, the most useful first. The queries are in the language of the app if it is
 * [active], and otherwise in the first active one, because a query understands no other language.
 */
@Composable
internal fun exampleQueries(active: List<String>): List<String> {
    if (stringResource(R.string.language) in active) return stringArrayResource(R.array.examples).asList()
    val context = LocalContext.current
    val configuration = Configuration(LocalConfiguration.current).apply {
        setLocale(Locale.forLanguageTag(active.first()))
    }
    return remember(context, configuration) {
        context.createConfigurationContext(configuration).resources.getStringArray(R.array.examples).asList()
    }
}

/**
 * What the app does, in one sentence, and as many of the [queries] as fit, the first ones first. All of it is as grey
 * as the hint in the field.
 */
@Composable
internal fun Examples(queries: List<String>, onClick: (String) -> Unit, modifier: Modifier = Modifier) {
    BoxWithConstraints(modifier) {
        val type = MaterialTheme.typography
        val color = MaterialTheme.colorScheme.onSurfaceVariant
        val paragraphs = listOf(
            stringResource(R.string.how_it_works).inPosterFont() to type.titleLarge.copy(color),
            stringResource(R.string.try_this).inPosterFont() to type.titleSmall.copy(color),
        )
        val explanation = paragraphs.map { (text, style) -> heightOf(text, style, maxWidth) }.reduce(Dp::plus)
        val row = rowHeight(type.titleLarge)
        val isExplained = maxHeight - explanation >= row * FEWEST_QUERIES
        val rows = wholeRows(if (isExplained) maxHeight - explanation else maxHeight, row)
        Column {
            if (isExplained) {
                paragraphs.forEach { (text, style) ->
                    Text(
                        text,
                        Modifier.testTag(Tags.EXPLANATION).padding(SidePadding, ParagraphPadding),
                        style = style,
                    )
                }
            }
            queries.take(rows).forEach { query -> ExampleRow(query, row) { onClick(query) } }
        }
    }
}

/** The height of a whole [paragraph] in this [style] with its padding. */
@Composable
private fun heightOf(paragraph: AnnotatedString, style: TextStyle, width: Dp): Dp = with(LocalDensity.current) {
    val lineWidth = maxOf(0, (width - SidePadding * 2).roundToPx())
    val text = rememberTextMeasurer().measure(paragraph, style, constraints = Constraints(maxWidth = lineWidth))
    text.size.height.toDp() + ParagraphPadding * 2
}

@Composable
private fun ExampleRow(query: String, height: Dp, onClick: () -> Unit) {
    Box(
        Modifier
            .testTag(Tags.EXAMPLE)
            .fillMaxWidth()
            .clickable(role = Role.Button, onClick = onClick)
            .height(height)
            .padding(horizontal = SidePadding),
        Alignment.CenterStart,
    ) {
        // With a large font, the row is high enough for two lines.
        val style = MaterialTheme.typography.titleLarge.copy(MaterialTheme.colorScheme.onSurfaceVariant)
        FittingText(AnnotatedString(query), style, maxLines = if (height > SmallestRow) 2 else 1)
    }
}
