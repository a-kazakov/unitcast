package net.akazakov.unitcast.ui

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement.spacedBy
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.placeCursorAtEnd
import androidx.compose.foundation.text.input.setTextAndSelectAll
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import net.akazakov.unitcast.calculation.UnitWord
import net.akazakov.unitcast.ui.theme.inPosterFont

/** The height of the row of keys: a full touch target, more with a large font. */
@Composable
internal fun keysHeight(): Dp =
    with(LocalDensity.current) { maxOf(48.dp, MaterialTheme.typography.titleSmall.lineHeight.toDp() + 16.dp) }

/**
 * One row right above the keyboard and as wide as it: the [units] that may follow the text. It keeps its place if there
 * are none.
 */
@Composable
internal fun Keys(units: List<UnitWord>?, field: TextFieldState, modifier: Modifier = Modifier) {
    val scroll = rememberScrollState()
    // New units start where the user can see them.
    LaunchedEffect(units) { scroll.scrollTo(0) }
    Row(
        modifier.testTag(Tags.KEYS).height(keysHeight()).horizontalScroll(scroll).padding(horizontal = Margin),
        spacedBy(6.dp),
        Alignment.CenterVertically,
    ) {
        units.orEmpty().forEach { unit -> Key(unit.text) { field.typeUnit(unit.text) } }
    }
}

@Composable
private fun Key(label: String, onClick: () -> Unit) {
    FilledTonalButton(
        onClick,
        shapes = ButtonDefaults.shapes(MaterialTheme.shapes.small, pressedShape = MaterialTheme.shapes.large),
        modifier = Modifier.testTag(Tags.UNIT).defaultMinSize(minWidth = 48.dp),
        contentPadding = PaddingValues(horizontal = 12.dp),
    ) {
        val style = MaterialTheme.typography.titleSmall.directedAs(label)
        Text(label.inPosterFont(), maxLines = 1, softWrap = false, style = style)
    }
}

/**
 * Adds [unit] to the end of the text, because the row of units is about the whole text. In an empty field the cursor
 * stays before the unit: the number goes there.
 */
internal fun TextFieldState.typeUnit(unit: String) = if (text.isBlank()) {
    setTextAndSelectAll(" $unit")
    edit { selection = TextRange.Zero }
} else {
    val end = spaceAt(text.length) + unit
    edit {
        append(end)
        placeCursorAtEnd()
    }
}

/** What separates a word from the text before the position [index]. */
private fun TextFieldState.spaceAt(index: Int): String = if (index == 0 || text[index - 1] in " (/") "" else " "
