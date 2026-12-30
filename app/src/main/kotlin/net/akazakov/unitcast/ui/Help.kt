package net.akazakov.unitcast.ui

import androidx.compose.foundation.layout.Arrangement.spacedBy
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringArrayResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import net.akazakov.unitcast.R

/** Opens [Help]. It is as wide as its text, whatever space it gets. */
@Composable
internal fun HelpButton(onClick: () -> Unit, modifier: Modifier = Modifier) {
    Box(modifier, Alignment.Center) {
        OutlinedButton(onClick, shapes = ButtonDefaults.shapes()) { Text(stringResource(R.string.how_it_works)) }
    }
}

/** How to use the calculator, in a few lines. It opens only when the user asks for it. */
@Composable
internal fun Help(onDismiss: () -> Unit, modifier: Modifier = Modifier) {
    AlertDialog(
        onDismiss,
        confirmButton = { TextButton(onDismiss) { Text(stringResource(R.string.got_it)) } },
        modifier = modifier.testTag(Tags.HELP),
        title = { Text(stringResource(R.string.how_it_works)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), spacedBy(12.dp)) {
                Text(stringResource(R.string.help_type))
                Text(
                    stringArrayResource(R.array.help_examples).joinToString("\n"),
                    color = MaterialTheme.colorScheme.primary,
                )
                stringArrayResource(R.array.help_lines).forEach { Text(it) }
            }
        },
    )
}
