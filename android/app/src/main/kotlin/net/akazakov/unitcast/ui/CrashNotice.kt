package net.akazakov.unitcast.ui

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.text.BidiFormatter
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.CreateDocument
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.launch
import net.akazakov.unitcast.R
import net.akazakov.unitcast.data.CrashReports

private const val TEXT_FILE = "text/plain"

/** On most phones, this leaves room for the buttons in the same line. */
private val WidestChoice = 208.sp

/** Offers the report about the last crash, if there is one in [reports]. */
@Composable
internal fun CrashNotice(reports: CrashReports, modifier: Modifier = Modifier) {
    var withQuery by rememberSaveable { mutableStateOf(true) }
    val saver = rememberLauncherForActivityResult(CreateDocument(TEXT_FILE)) { file ->
        if (file != null) reports.save(file, withQuery)
    }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val crash = reports.crash.collectAsStateWithLifecycle().value ?: return
    val share: () -> Unit = { scope.launch { reports.share(crash, withQuery)?.let(context::share) } }
    CrashNotice(
        crash.query,
        withQuery,
        onWithQueryChange = { withQuery = it },
        onSave = {
            try {
                saver.launch(crash.fileName)
            } catch (_: ActivityNotFoundException) {
                // The user has turned off the app that saves files.
                share()
            }
        },
        onShare = share,
        onDismiss = { reports.dismiss(crash) },
        modifier,
    )
}

private fun Context.share(report: Uri) {
    val send = Intent(Intent.ACTION_SEND).setType(TEXT_FILE).putExtra(Intent.EXTRA_STREAM, report)
        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    // The list of apps gets its permission from this.
    send.clipData = ClipData.newRawUri(null, report)
    startActivity(Intent.createChooser(send, null))
}

/** Says that the app has crashed. The report has the [query] in it only [if the user wants that][withQuery]. */
@Composable
internal fun CrashNotice(
    query: String?,
    withQuery: Boolean,
    onWithQueryChange: (Boolean) -> Unit,
    onSave: () -> Unit,
    onShare: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier.testTag(Tags.CRASH).fillMaxWidth(),
        MaterialTheme.shapes.medium,
        MaterialTheme.colorScheme.surfaceContainer,
        MaterialTheme.colorScheme.onSurfaceVariant,
    ) {
        // A low window may not have the height for all of it.
        Column(Modifier.verticalScroll(rememberScrollState()).padding(start = SidePadding)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.crashed), Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                Action(R.drawable.ic_close, R.string.dismiss, onDismiss)
            }
            FlowRow(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                itemVerticalAlignment = Alignment.CenterVertically,
            ) {
                if (!query.isNullOrBlank()) QueryChoice(query, withQuery, onWithQueryChange)
                // After the choice, so that nobody passes the query on without having seen it.
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Action(R.drawable.ic_share, R.string.share_report, onShare)
                    TextButton(onSave) { Text(stringResource(R.string.save_report)) }
                }
            }
        }
    }
}

@Composable
private fun QueryChoice(query: String, isChosen: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier
            .widthIn(max = with(LocalDensity.current) { WidestChoice.toDp() })
            .toggleable(isChosen, role = Role.Checkbox, onValueChange = onChange)
            .heightIn(min = SmallestRow),
        Arrangement.spacedBy(8.dp),
        Alignment.CenterVertically,
    ) {
        Checkbox(isChosen, onCheckedChange = null)
        Text(
            stringResource(R.string.with_last_query, BidiFormatter.getInstance().unicodeWrap(query)),
            Modifier.padding(end = SidePadding),
            maxLines = 3,
            overflow = TextOverflow.Ellipsis,
            style = MaterialTheme.typography.bodyMedium,
        )
    }
}
