package net.akazakov.unitcast.ui

import androidx.compose.foundation.layout.Arrangement.spacedBy
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import net.akazakov.unitcast.R
import net.akazakov.unitcast.model.Attempt

/**
 * What became of the latest phrases that the engine did not understand: the formula of the model, why the user did not
 * see its answer, and the time that it took. It is for the work on the app, so it has no translation.
 */
@Composable
internal fun AttemptsScreen(attempts: List<Attempt>, onBack: () -> Unit, modifier: Modifier = Modifier) {
    PageLayout(stringResource(R.string.on_device_model), onBack, modifier.testTag(Tags.ATTEMPTS_SCREEN)) { end ->
        LazyColumn(Modifier.weight(1f).padding(horizontal = 20.dp), contentPadding = end) {
            if (attempts.isEmpty()) item { Text(stringResource(R.string.no_attempts)) }
            items(attempts) { AttemptRow(it) }
        }
    }
}

@Composable
private fun AttemptRow(attempt: Attempt, modifier: Modifier = Modifier) {
    Column(modifier.padding(vertical = 8.dp), spacedBy(2.dp)) {
        Text(attempt.phrase, style = MaterialTheme.typography.titleMedium)
        attempt.formula?.let { Text(it) }
        val outcome = listOfNotNull(
            attempt.refusal?.label ?: stringResource(R.string.attempt_answered),
            attempt.details.ifEmpty { null },
            stringResource(R.string.attempt_time, attempt.time.inWholeMilliseconds),
        )
        Text(
            outcome.joinToString(" · "),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.bodyMedium,
        )
    }
}
