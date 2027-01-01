package net.akazakov.unitcast.ui

import android.content.ClipData
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.Clipboard
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.toClipEntry

/**
 * A text field copies and cuts what it shows, so also the marks of the direction that [ShownText] adds. A query with
 * them would not be understood when it is pasted. The [content] copies without them.
 */
@Composable
internal fun PlainCopies(content: @Composable () -> Unit) {
    val clipboard = LocalClipboard.current
    val plain = remember(clipboard) { PlainClipboard(clipboard) }
    CompositionLocalProvider(LocalClipboard provides plain, content = content)
}

private class PlainClipboard(private val clipboard: Clipboard) : Clipboard by clipboard {
    override suspend fun setClipEntry(clipEntry: ClipEntry?) = clipboard.setClipEntry(clipEntry?.withoutMarks())
}

private fun ClipEntry.withoutMarks(): ClipEntry {
    val text = clipData.getItemAt(0).text ?: return this
    return ClipData.newPlainText(clipData.description.label, text.filterNot { it in directionMarks }).toClipEntry()
}
