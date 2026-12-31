package net.akazakov.unitcast.ui

import android.content.ClipData
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.hapticfeedback.HapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.Clipboard
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.toClipEntry
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import net.akazakov.unitcast.engine.AnswerCopy
import net.akazakov.unitcast.engine.ShownAnswer

private const val MARK_MILLIS = 1_500L

/** Copies answers, and knows which one has just been copied and which one shows the [menu] of the ways to copy it. */
@Stable
internal class CopyState(
    private val clipboard: Clipboard,
    private val haptics: HapticFeedback,
    private val scope: CoroutineScope,
    private val onCopy: (ShownAnswer) -> Unit,
) {
    private var copied by mutableStateOf<ShownAnswer?>(null)
    private var job: Job? = null
    val menu = MenuState()
    private var offered by mutableStateOf<ShownAnswer?>(null)

    fun isCopied(answer: ShownAnswer): Boolean = copied === answer

    /** Whether the menu is open for this [answer]. */
    fun isOffered(answer: ShownAnswer): Boolean = menu.isOpen && offered === answer

    fun onClick(answer: ShownAnswer) {
        if (!menu.isClosedByClick()) copy(answer, answer.copies.first())
    }

    /** Without a choice, a long press does the same as a tap. */
    fun onLongClick(answer: ShownAnswer) {
        val first = answer.copies.first()
        if (answer.copies.size == 1) return copy(answer, first)
        offered = answer
        menu.open()
    }

    fun copy(answer: ShownAnswer, copy: AnswerCopy) {
        menu.close()
        haptics.performHapticFeedback(HapticFeedbackType.Confirm)
        onCopy(answer)
        job?.cancel()
        job = scope.launch {
            clipboard.setClipEntry(ClipData.newPlainText(copy.text, copy.text).toClipEntry())
            copied = answer
            delay(MARK_MILLIS)
            copied = null
        }
    }
}

@Composable
internal fun rememberCopyState(onCopy: (ShownAnswer) -> Unit): CopyState {
    val clipboard = LocalClipboard.current
    val haptics = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val currentOnCopy by rememberUpdatedState(onCopy)
    return remember(clipboard, haptics, scope) { CopyState(clipboard, haptics, scope) { currentOnCopy(it) } }
}
