package net.akazakov.unitcast.ui

import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.InlineTextContent
import androidx.compose.foundation.text.appendInlineContent
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import net.akazakov.unitcast.calculation.ParsedLine
import net.akazakov.unitcast.calculation.PickedReading
import net.akazakov.unitcast.calculation.WordChoice
import net.akazakov.unitcast.calculation.placeOf

private const val WORD_JOINER = '\u2060'

/** The query as a formula, or what is wrong with it. */
@Composable
internal fun ParsedLineText(
    state: ScreenState,
    guard: MenuGuard,
    onPick: (PickedReading) -> Unit,
    modifier: Modifier = Modifier,
) {
    BoxWithConstraints(modifier.padding(horizontal = SidePadding), contentAlignment = Alignment.CenterStart) {
        if (state.problem != null) {
            FittingText(
                AnnotatedString(stringResource(state.problem.kind.message())),
                MaterialTheme.typography.titleMedium.copy(color = MaterialTheme.colorScheme.error),
                Modifier.testTag(Tags.PARSED).semantics { liveRegion = LiveRegionMode.Polite },
                space = maxHeight,
            )
        } else if (state.result != null) {
            Formula(state.result, state.isStale, maxHeight, guard, onPick)
        }
    }
}

/** The formula of a [result]. An ambiguous word is a control that opens a menu of its readings. */
@Composable
private fun Formula(result: Result, isStale: Boolean, space: Dp, guard: MenuGuard, onPick: (PickedReading) -> Unit) {
    val formula = remember(result) { FormulaText(result.parsed, result.words) }
    val style = MaterialTheme.typography.titleMedium.copy(color = MaterialTheme.colorScheme.onSurfaceVariant)
    val controls = mutableMapOf<String, InlineTextContent>()
    formula.words.forEach { (id, word) ->
        key(id) {
            controls[id] =
                readingsControl(word.choice, word.name, style.directedAs(formula.text), !isStale, guard, onPick)
        }
    }
    FittingText(
        formula.text,
        style,
        Modifier.testTag(Tags.PARSED).alpha(if (isStale) STALE_ALPHA else 1f),
        controls = controls,
        space = space,
    )
}

/** The [line] as the screen shows it, where each of the [ambiguous] words leaves its place to a control. */
internal class FormulaText(line: ParsedLine, ambiguous: List<WordChoice>) {
    /** A word and the [name] that the formula shows for it. */
    class Word(val choice: WordChoice, val name: String)

    /** By the names of their places in the [text]. */
    val words: Map<String, Word>
    val text: AnnotatedString

    init {
        val shown = ShownText(line.text)
        val places = ambiguous
            .mapNotNull { word -> line.placeOf(word.span)?.let { word to shown.placeOf(it) } }
            .sortedBy { (_, place) -> place.start }
            // Two words can share a place if the formula shows neither.
            .distinctBy { (_, place) -> place }
        val words = mutableMapOf<String, Word>()
        text = buildAnnotatedString {
            var end = 0
            places.forEachIndexed { index, (choice, place) ->
                val word = Word(choice, shown.text.substring(place.start, place.end))
                words["$index"] = word
                append(shown.text, end, place.start)
                appendInlineContent("$index", word.name)
                // A line must not end before an exponent or a denominator.
                if (shown.text.getOrNull(place.end)?.isWhitespace() == false) append(WORD_JOINER)
                end = place.end
            }
            append(shown.text, end, shown.text.length)
        }
        this.words = words
    }
}
