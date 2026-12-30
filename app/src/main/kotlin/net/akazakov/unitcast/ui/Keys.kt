package net.akazakov.unitcast.ui

import androidx.compose.foundation.layout.Arrangement.spacedBy
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringArrayResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.unit.dp
import net.akazakov.unitcast.R

private val keys = listOf("+", "−", "×", "÷", "^", "(", ")", "in")

internal val KeysHeight = 52.dp

/** Signs that a letter keyboard hides behind a switch. */
@Composable
internal fun Keys(onClick: (String) -> Unit, modifier: Modifier = Modifier) {
    val names = stringArrayResource(R.array.key_names)
    Row(modifier.testTag(Tags.KEYS), spacedBy(4.dp), Alignment.CenterVertically) {
        keys.forEachIndexed { index, key ->
            FilledTonalButton(
                onClick = { onClick(key) },
                shapes = ButtonDefaults.shapes(),
                modifier = Modifier.weight(1f).semantics { contentDescription = names[index] },
                contentPadding = PaddingValues(0.dp),
            ) {
                Text(key, maxLines = 1, softWrap = false, style = MaterialTheme.typography.titleMedium)
            }
        }
    }
}

/** Types [key] at the cursor, a word with spaces around it. */
internal fun TextFieldState.type(key: String) = edit {
    val start = selection.min
    val isWord = key.first().isLetter()
    val before = if (isWord && start > 0 && charAt(start - 1) != ' ') " " else ""
    val typed = before + key + if (isWord) " " else ""
    replace(start, selection.max, typed)
    selection = TextRange(start + typed.length)
}
