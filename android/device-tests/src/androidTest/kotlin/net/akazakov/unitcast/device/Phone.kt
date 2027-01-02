package net.akazakov.unitcast.device

import android.accessibilityservice.AccessibilityServiceInfo
import android.app.UiAutomation
import android.os.Build
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import android.view.InputDevice
import android.view.KeyCharacterMap
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.ViewConfiguration
import androidx.test.platform.app.InstrumentationRegistry

/** The device, used from outside the app, like a user would. */
internal object Phone {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val automation: UiAutomation = instrumentation.uiAutomation.apply {
        serviceInfo = serviceInfo.apply {
            flags = flags or AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS or
                AccessibilityServiceInfo.FLAG_INCLUDE_NOT_IMPORTANT_VIEWS
        }
    }
    val log = AppLog(automation)
    private val keys = KeyCharacterMap.load(KeyCharacterMap.VIRTUAL_KEYBOARD)

    /** Runs a [command] without a shell, so it has no quotes or pipes. */
    fun run(command: String): String =
        ParcelFileDescriptor.AutoCloseInputStream(automation.executeShellCommand(command)).bufferedReader()
            .use { it.readText().trim() }

    /** Starts the app as the launcher does, and waits for it. */
    fun open() {
        run("am start -W -a android.intent.action.MAIN -c android.intent.category.LAUNCHER -n $APP/.MainActivity")
    }

    fun screen(): Screen {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            automation.clearCache()
        } else {
            // This clears the cache too. Without it, old nodes stay.
            automation.serviceInfo = automation.serviceInfo
        }
        return screenOf(automation.windows)
    }

    fun tap(element: Element) = touch(element, TAP_MILLIS)

    fun longPress(element: Element) = touch(element, ViewConfiguration.getLongPressTimeout() + LONGER_MILLIS)

    /** Returns when the app has handled it. */
    private fun touch(element: Element, millis: Long) {
        val (x, y) = element.touchPoint
        val start = SystemClock.uptimeMillis()
        send(MotionEvent.ACTION_DOWN, x, y, start)
        // How long the finger stays.
        SystemClock.sleep(millis)
        send(MotionEvent.ACTION_UP, x, y, start)
    }

    private fun send(action: Int, x: Int, y: Int, start: Long) {
        val event = MotionEvent.obtain(start, SystemClock.uptimeMillis(), action, x.toFloat(), y.toFloat(), 0)
        event.source = InputDevice.SOURCE_TOUCHSCREEN
        automation.injectInputEvent(event, true)
        event.recycle()
    }

    fun type(text: String) = keys.getEvents(text.toCharArray()).forEach { automation.injectInputEvent(it, true) }

    fun press(key: Int) {
        val time = SystemClock.uptimeMillis()
        listOf(KeyEvent.ACTION_DOWN, KeyEvent.ACTION_UP).forEach { action ->
            val event = KeyEvent(time, time, action, key, 0, 0, KeyCharacterMap.VIRTUAL_KEYBOARD, 0)
            event.source = InputDevice.SOURCE_KEYBOARD
            automation.injectInputEvent(event, true)
        }
    }

    private const val TAP_MILLIS = 40L
    private const val LONGER_MILLIS = 200L
}
