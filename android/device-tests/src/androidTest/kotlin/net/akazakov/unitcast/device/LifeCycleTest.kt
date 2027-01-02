package net.akazakov.unitcast.device

import android.os.SystemClock
import android.view.KeyEvent
import org.junit.Test

/** What happens to the app from outside, at every place that a tap leads to. */
class LifeCycleTest {
    @Test
    fun everyPlace() = expectNone(Walk(listOf(Gesture.Tap, Gesture.LongPress)) { disturb() }.run())

    private fun Walk.disturb() {
        val before = Phone.settled()
        Look.entries.forEach { look ->
            look.use {
                Phone.afterGesture()
                isAlive()
            }
            expectSame(before, "after $look")
        }
        Phone.press(KeyEvent.KEYCODE_HOME)
        Phone.await("The app does not leave") { !it.isOfApp }
        Phone.open()
        expectSame(before, "after Home")

        Phone.press(KeyEvent.KEYCODE_HOME)
        Phone.await("The app does not leave") { !it.isOfApp }
        endProcess()
        Phone.open()
        isAlive(mayRestart = true)
        expectSame(before, "after the end of its process")

        take(Press(KeyEvent.KEYCODE_BACK))
        take(Press(KeyEvent.KEYCODE_BACK))
    }

    /** The system does this when it needs the memory. The emulator lets the shell do it as root. */
    private fun endProcess() {
        val end = SystemClock.uptimeMillis() + END_MILLIS
        while (Phone.process().isNotEmpty()) {
            check(SystemClock.uptimeMillis() < end) { "The process does not end" }
            // The app has to save its state first.
            SystemClock.sleep(PAUSE_MILLIS)
            Phone.run("su 0 kill -9 ${Phone.process()}")
        }
    }

    /** The page and the text of the user stay. An open menu may close. */
    private fun Walk.expectSame(before: Screen, moment: String) {
        fun Screen.state() = page to field?.text
        val old = before.state()
        // While the system makes the screen anew, there is nothing on it.
        val new = Phone.waitFor { it.state() == old }.state()
        isAlive()
        if (old != new) report("The page and the field are $new instead of $old $moment")
    }

    private companion object {
        const val END_MILLIS = 20_000L
        const val PAUSE_MILLIS = 1_000L
    }
}
