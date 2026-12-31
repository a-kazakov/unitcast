package net.akazakov.unitcast.ui

import android.os.SystemClock
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.InlineTextContent
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuDefaults
import androidx.compose.material3.SelectableDropdownMenuItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.input.pointer.pointerInput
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
import androidx.compose.ui.window.PopupProperties
import androidx.navigationevent.NavigationEventInfo
import androidx.navigationevent.compose.NavigationBackHandler
import androidx.navigationevent.compose.rememberNavigationEventState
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
    var isTapped by remember(word) { mutableStateOf(false) }
    // The start of the last touch, and the moment when a touch anywhere has closed the menu.
    var touchedAt by remember(word) { mutableLongStateOf(Long.MAX_VALUE) }
    var dismissedAt by remember(word) { mutableLongStateOf(0) }
    val isOpen = isTapped && enabled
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
                .pointerInput(word) {
                    awaitEachGesture { touchedAt = awaitFirstDown(requireUnconsumed = false).uptimeMillis }
                }
                .clickable(enabled, role = Role.DropdownList) {
                    // The menu closes on any touch, so the one on its control must not open it again.
                    isTapped = !isOpen && dismissedAt < touchedAt
                    touchedAt = Long.MAX_VALUE
                }
                .semantics {
                    val toggle = {
                        isTapped = !isOpen
                        true
                    }
                    // TalkBack says whether the menu is open.
                    if (isOpen) collapse(action = toggle)
                    if (enabled && !isOpen) expand(action = toggle)
                }
                .padding(start = em * START, end = em * END),
        )
    }
    if (isOpen) {
        Readings(
            word,
            onClick = {
                isTapped = false
                onPick(it)
            },
            onDismiss = {
                isTapped = false
                dismissedAt = SystemClock.uptimeMillis()
            },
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
            style = style,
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
    NavigationBackHandler(rememberNavigationEventState(NavigationEventInfo.None), onBackCompleted = onDismiss)
    // A menu that takes the focus would close the keyboard. This one lies above it and closes on any other tap.
    DropdownMenu(
        expanded = true,
        onDismiss,
        properties = PopupProperties(focusable = false),
        shape = MaterialTheme.shapes.large,
        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
    ) {
        word.options.forEachIndexed { index, option ->
            SelectableDropdownMenuItem(
                selected = option.reading == word.selected,
                onClick = { onClick(PickedReading.of(word.span, option.reading)) },
                text = { Text(option.name.inPosterFont(), style = MaterialTheme.typography.titleMedium) },
                shapes = MenuDefaults.itemShape(index, word.options.size),
                modifier = Modifier.testTag(Tags.READING),
                selectedLeadingIcon = { Icon(painterResource(R.drawable.ic_check), contentDescription = null) },
            )
        }
    }
}
