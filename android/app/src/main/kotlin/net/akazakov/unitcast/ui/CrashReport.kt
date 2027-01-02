package net.akazakov.unitcast.ui

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.icu.text.DateFormat
import android.net.Uri
import android.text.BidiFormatter
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.CreateDocument
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement.spacedBy
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import net.akazakov.unitcast.R
import net.akazakov.unitcast.data.CrashReports
import java.time.Instant
import java.util.Date
import java.util.Locale
import android.text.format.DateFormat as SystemDateFormat

private const val TEXT_FILE = "text/plain"

/** Opens the report about a crash at this [time]. */
@Composable
internal fun CrashReportRow(time: Instant, onClick: () -> Unit, position: Position) {
    val language = stringResource(R.string.language)
    SegmentedListItem(
        onClick,
        ListItemDefaults.segmentedShapes(position.index, position.count),
        supportingContent = { Text(dayAndTime(time, language, LocalContext.current)) },
        colors = rowColors(),
    ) {
        Text(stringResource(R.string.crash_report))
    }
}

/** With the hours as the user has chosen them for the device, and with the digits of the other dates. */
private fun dayAndTime(time: Instant, language: String, context: Context): String {
    val parts = if (SystemDateFormat.is24HourFormat(context)) "MMMMdHm" else "MMMMdhm"
    val locale = Locale.Builder().setLocale(formatLocaleOf(language)).setExtension('u', "nu-latn").build()
    return DateFormat.getInstanceForSkeleton(parts, locale).format(Date.from(time))
}

/** What the user can do with the report about the last crash in [reports]. It closes when the report is too old. */
@Composable
internal fun CrashReportScreen(reports: CrashReports, onBack: () -> Unit, modifier: Modifier = Modifier) {
    // It has to be there before the crash is known again, if Android has ended the process meanwhile.
    var isChoosingFile by rememberSaveable { mutableStateOf(false) }
    val context = LocalContext.current
    val saver = rememberLauncherForActivityResult(CreateDocument(TEXT_FILE)) { file ->
        isChoosingFile = false
        if (file != null) {
            reports.save(file) { Toast.makeText(context, R.string.report_not_saved, Toast.LENGTH_LONG).show() }
        }
    }
    val scope = rememberCoroutineScope()
    val crash = reports.crash.collectAsStateWithLifecycle().value
    val share: () -> Unit = { scope.launch { crash?.let { reports.share(it) }?.let(context::share) } }
    val isOver by remember(reports) { reports.recentTime.map { it == null } }.collectAsStateWithLifecycle(false)
    val close by rememberUpdatedState(onBack)
    // The launcher has to stay until the user has chosen the file.
    if (isOver && !isChoosingFile) LaunchedEffect(Unit) { close() }
    CrashReportScreen(
        crash?.query,
        crash?.withQuery?.collectAsStateWithLifecycle()?.value == true,
        onWithQueryChange = { crash?.choose(it) },
        onSave = {
            try {
                crash?.let {
                    isChoosingFile = true
                    saver.launch(it.fileName)
                }
            } catch (_: ActivityNotFoundException) {
                isChoosingFile = false
                // The user has turned off the app that saves files.
                share()
            }
        },
        onShare = share,
        onBack,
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

/** The report has the [query] in it only [if the user wants that][withQuery]. */
@Composable
internal fun CrashReportScreen(
    query: String?,
    withQuery: Boolean,
    onWithQueryChange: (Boolean) -> Unit,
    onSave: () -> Unit,
    onShare: () -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    PageLayout(stringResource(R.string.crash_report), onBack, modifier.testTag(Tags.CRASH_SCREEN)) { end ->
        Column(
            Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 12.dp).padding(end),
            spacedBy(ListItemDefaults.SegmentedGap),
        ) {
            val hasQuery = !query.isNullOrBlank()
            val first = if (hasQuery) 1 else 0
            val rows = first + 2
            // Before the buttons, so that nobody passes the query on without having seen it.
            if (hasQuery) QueryChoice(query, withQuery, onWithQueryChange, Position(0, rows))
            ButtonRow(R.string.save_report, onSave, Position(first, rows))
            ButtonRow(R.string.share_report, onShare, Position(first + 1, rows))
        }
    }
}

@Composable
private fun QueryChoice(query: String, isChosen: Boolean, onChange: (Boolean) -> Unit, position: Position) {
    SegmentedListItem(
        isChosen,
        onChange,
        ListItemDefaults.segmentedShapes(position.index, position.count),
        leadingContent = { Checkbox(isChosen, onCheckedChange = null) },
        colors = rowColors(),
    ) {
        Text(
            stringResource(R.string.with_last_query, BidiFormatter.getInstance().unicodeWrap(query)),
            maxLines = 3,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun ButtonRow(@StringRes name: Int, onClick: () -> Unit, position: Position) {
    SegmentedListItem(
        onClick,
        ListItemDefaults.segmentedShapes(position.index, position.count),
        colors = rowColors(),
    ) {
        Text(stringResource(name))
    }
}
