package net.akazakov.unitcast.ui

import android.os.SystemClock
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreInterceptKeyBeforeSoftKeyboard
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput

/** Knows the open menu of a screen, whose window does not stop the touches outside of it, and what else Back ends. */
internal class MenuGuard {
    private var menu: MenuState? = null

    /** Stops what the screen waits for. */
    var cancel: (() -> Unit)? = null
    private var touchedAt = 0L

    fun onOpen(menu: MenuState) {
        this.menu = menu
    }

    fun onLeave(menu: MenuState) {
        if (this.menu === menu) this.menu = null
    }

    /**
     * Before Android 13, the keyboard gets the back key first and would close instead of the menu. This one closes the
     * open menu before that, or cancels what the screen waits for, and tells whether there is one of them.
     */
    fun onKeyBeforeKeyboard(event: KeyEvent): Boolean {
        val end = menu?.let { it::close } ?: cancel
        if (end == null || event.key != Key.Back) return false
        if (event.type == KeyEventType.KeyUp) end()
        return true
    }

    /** The menu got to know about a touch outside. The screen may get the same touch before or after this. */
    fun onTouchOutside() {
        touchedAt = SystemClock.uptimeMillis()
    }

    /** Closes the open menu, and tells whether a touch that began [at] this time has closed it. */
    fun closesMenu(at: Long): Boolean {
        val open = menu ?: return touchedAt >= at
        open.close()
        return true
    }
}

/**
 * For a screen with menus that have this [guard]. The touch that closes a menu does nothing else: it presses no button
 * and copies no answer. The back key closes the menu and not the keyboard.
 */
internal fun Modifier.guardedBy(guard: MenuGuard): Modifier =
    onPreInterceptKeyBeforeSoftKeyboard(guard::onKeyBeforeKeyboard).pointerInput(guard) {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false, PointerEventPass.Initial)
            if (!guard.closesMenu(down.uptimeMillis)) return@awaitEachGesture
            down.consume()
            do {
                val event = awaitPointerEvent(PointerEventPass.Initial)
                event.changes.forEach { it.consume() }
            } while (event.changes.any { it.pressed })
        }
    }
