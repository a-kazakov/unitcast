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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import net.akazakov.unitcast.calculation.AnswerCopy
import net.akazakov.unitcast.calculation.ShownAnswer

private const val MARK_MILLIS = 1_500L

/** Copies answers, and knows which one has just been copied and which one shows the [menu] of the ways to copy it. */
@Stable
internal class CopyState(
    private val clipboard: Clipboard,
    private val haptics: HapticFeedback,
    private val scope: CoroutineScope,
    guard: MenuGuard,
    private val onCopy: (ShownAnswer) -> Unit,
) {
    private var copied by mutableStateOf<ShownAnswer?>(null)
    private var job: Job? = null
    val menu = MenuState(guard)
    private var offered by mutableStateOf<ShownAnswer?>(null)
    private var offer: Job? = null

    /** What the menu offers. The numbers with more digits come last, when they are ready. */
    var ways by mutableStateOf(emptyList<AnswerCopy>())
        private set

    fun isCopied(answer: ShownAnswer): Boolean = copied === answer

    /** Whether the menu is open for this [answer]. */
    fun isOffered(answer: ShownAnswer): Boolean = menu.isOpen && offered === answer

    fun onClick(answer: ShownAnswer) {
        copy(answer, answer.copies.first())
    }

    /** Without a choice, a long press does the same as a tap. */
    fun onLongClick(answer: ShownAnswer) {
        offer?.cancel()
        val copies = answer.copies
        if (copies.size > 1) {
            open(answer, copies)
        } else if (!answer.mayBePrecise) {
            return copy(answer, copies.first())
        }
        offer = scope.launch {
            val precise = withContext(Dispatchers.Default) { answer.preciseCopies() }
            when {
                precise.isEmpty() -> if (copies.size == 1) copy(answer, copies.first())

                copies.size == 1 -> open(answer, copies + precise)

                // The user may have closed the menu in the meantime.
                isOffered(answer) -> ways = copies + precise
            }
        }
    }

    private fun open(answer: ShownAnswer, ways: List<AnswerCopy>) {
        offered = answer
        this.ways = ways
        menu.open()
    }

    fun copy(answer: ShownAnswer, copy: AnswerCopy) {
        offer?.cancel()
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
internal fun rememberCopyState(guard: MenuGuard, onCopy: (ShownAnswer) -> Unit): CopyState {
    val clipboard = LocalClipboard.current
    val haptics = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val currentOnCopy by rememberUpdatedState(onCopy)
    return remember(clipboard, haptics, scope, guard) {
        CopyState(clipboard, haptics, scope, guard) { currentOnCopy(it) }
    }
}
