package net.akazakov.unitcast.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.InlineTextContent
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuDefaults
import androidx.compose.material3.SelectableDropdownMenuItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.collapse
import androidx.compose.ui.semantics.expand
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.Placeholder
import androidx.compose.ui.text.PlaceholderVerticalAlign
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.em
import net.akazakov.unitcast.R
import net.akazakov.unitcast.calculation.PickedReading
import net.akazakov.unitcast.engine.WordChoice
import net.akazakov.unitcast.ui.theme.inPosterFont

// Sizes of the control in em of the formula, so that it shrinks with it.
private const val HEIGHT = 1.25f
private const val MARGIN = 0.1f
private const val START = 0.4f
private const val ARROW = 1.1f
private const val END = 0.1f
private const val CORNER = 0.4f

/** The control for a [word] that the formula shows as [name], in the [style] of the formula. */
@Composable
internal fun readingsControl(
    word: WordChoice,
    name: String,
    style: TextStyle,
    enabled: Boolean,
    onPick: (PickedReading) -> Unit,
): InlineTextContent {
    // In em, because a distance in sp does not shrink with the font.
    val spacing = (style.letterSpacing.value / style.fontSize.value).em
    val nameStyle = style.copy(letterSpacing = spacing, lineHeight = TextUnit.Unspecified)
    val measurer = rememberTextMeasurer()
    val fontSize = with(LocalDensity.current) { style.fontSize.toPx() }
    val nameWidth = remember(measurer, name, nameStyle) {
        measurer.measure(name.inPosterFont(), nameStyle, softWrap = false).size.width
    }
    val width = MARGIN + START + (nameWidth + 1) / fontSize + ARROW + END + MARGIN
    return InlineTextContent(Placeholder(width.em, HEIGHT.em, PlaceholderVerticalAlign.TextCenter)) {
        BoxWithConstraints {
            // The formula may have shrunk.
            ReadingsControl(word, name, nameStyle, em = maxWidth / width, enabled, onPick)
        }
    }
}

/** The [name] of a [word] in the font size [em]. A tap opens a menu of the readings. */
@Composable
private fun ReadingsControl(
    word: WordChoice,
    name: String,
    style: TextStyle,
    em: Dp,
    enabled: Boolean,
    onPick: (PickedReading) -> Unit,
) {
    val menu = remember(word) { MenuState() }
    val isOpen = menu.isOpen && enabled
    // The arrow is at the end of the name, also if the formula and the screen have different directions.
    val direction = if (style.textDirection == TextDirection.Rtl) LayoutDirection.Rtl else LayoutDirection.Ltr
    CompositionLocalProvider(LocalLayoutDirection provides direction) {
        NameAndArrow(
            name,
            style,
            em,
            isOpen,
            Modifier
                .padding(horizontal = em * MARGIN)
                .testTag(Tags.WORD)
                .fillMaxSize()
                .clip(RoundedCornerShape(em * CORNER))
                .background(MaterialTheme.colorScheme.secondaryContainer)
                .closes(menu)
                .clickable(enabled, role = Role.DropdownList) {
                    val isClosed = menu.isClosedByClick()
                    if (isOpen) {
                        menu.close()
                    } else if (!isClosed) {
                        menu.open()
                    }
                }
                .semantics {
                    // TalkBack says whether the menu is open.
                    if (isOpen) {
                        collapse {
                            menu.close()
                            true
                        }
                    } else if (enabled) {
                        expand {
                            menu.open()
                            true
                        }
                    }
                }
                .padding(start = em * START, end = em * END),
        )
    }
    if (isOpen) {
        Readings(
            word,
            onClick = {
                menu.close()
                onPick(it)
            },
            onDismiss = menu::dismiss,
        )
    }
}

/** The arrow points up while the menu [isOpen]. */
@Composable
private fun NameAndArrow(name: String, style: TextStyle, em: Dp, isOpen: Boolean, modifier: Modifier = Modifier) {
    val turn by animateFloatAsState(if (isOpen) 180f else 0f, MaterialTheme.motionScheme.fastSpatialSpec())
    val color = MaterialTheme.colorScheme.onSecondaryContainer
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        Text(
            name.inPosterFont(),
            // The letters of some languages are higher than the control, but only their blank edges.
            Modifier.weight(1f).wrapContentHeight(unbounded = true),
            color = color,
            fontSize = with(LocalDensity.current) { em.toSp() },
            softWrap = false,
            maxLines = 1,
            style = style.directedAs(name),
        )
        Icon(
            painterResource(R.drawable.ic_drop_down),
            contentDescription = null,
            Modifier.size(em * ARROW).rotate(turn),
            tint = color,
        )
    }
}

/** The meanings that [word] can have in this query, in a menu at the control around it. */
@Composable
private fun Readings(word: WordChoice, onClick: (PickedReading) -> Unit, onDismiss: () -> Unit) {
    OpenMenu(onDismiss) {
        word.options.forEachIndexed { index, option ->
            SelectableDropdownMenuItem(
                selected = option.reading == word.selected,
                onClick = { onClick(PickedReading.of(word.span, option.reading)) },
                text = {
                    val style = MaterialTheme.typography.titleMedium.directedAs(option.name)
                    Text(option.name.inPosterFont(), style = style)
                },
                shapes = MenuDefaults.itemShape(index, word.options.size),
                modifier = Modifier.testTag(Tags.READING),
                selectedLeadingIcon = { Icon(painterResource(R.drawable.ic_check), contentDescription = null) },
            )
        }
    }
}
