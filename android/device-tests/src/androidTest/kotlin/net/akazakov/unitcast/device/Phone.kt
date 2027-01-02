package net.akazakov.unitcast.device

import android.accessibilityservice.AccessibilityServiceInfo
import android.app.UiAutomation
import android.content.ClipData
import android.content.ClipboardManager
import android.os.Build
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import android.view.InputDevice
import android.view.KeyCharacterMap
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.ViewConfiguration
import androidx.test.platform.app.InstrumentationRegistry

/** The device, used from outside of the app as a person uses it. */
internal object Phone {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    val automation: UiAutomation = instrumentation.uiAutomation.apply {
        serviceInfo = serviceInfo.apply {
            flags = flags or AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS or
                AccessibilityServiceInfo.FLAG_INCLUDE_NOT_IMPORTANT_VIEWS
        }
    }
    val log = AppLog(automation)
    private val keys = KeyCharacterMap.load(KeyCharacterMap.VIRTUAL_KEYBOARD)

    /** Android 8 makes it only on a thread with a looper, so the first use is on the main one. */
    private val clipboard by lazy { instrumentation.context.getSystemService(ClipboardManager::class.java) }

    /** Runs a [command] without a shell, so it knows no quotes and no pipes. */
    fun run(command: String): String =
        ParcelFileDescriptor.AutoCloseInputStream(automation.executeShellCommand(command)).bufferedReader()
            .use { it.readText().trim() }

    /** Starts the app as the launcher does. It comes back if it is open already. */
    fun open() = check(start(WAIT_MILLIS)) { "The app does not come up" }

    private fun start(millis: Long): Boolean {
        run("am start -a android.intent.action.MAIN -c android.intent.category.LAUNCHER -n $APP/.MainActivity")
        return waitFor(millis) { it.controls.isNotEmpty() }.controls.isNotEmpty()
    }

    /**
     * The app as it is after the installation. Android removes the old task up to a second after `pm clear`. If the app
     * starts before that, Android ends the new process together with the old task: at once, or only when another app
     * covers it, such as a browser, which looks like a crash. If the app does not come up, this repeats everything.
     */
    fun openAnew(): Screen {
        val isOpen = generateSequence {
            run("am start -n ${instrumentation.context.packageName}/${Background::class.java.name}")
            run("pm clear $APP")
            awaitNoTask()
            Look.restore()
            start(SETTLE_MILLIS)
        }.take(STARTS).any { it }
        check(isOpen) { "The app does not come up" }
        // The examples are the last thing that appears before the app can calculate.
        val first = await("The app does not get ready") { screen ->
            val field = screen.field
            field?.text == "" && screen.controls.any { it !in field.all } && screen.isWide == Look.Landscape.isOn
        }
        log.takeEnd()
        return first
    }

    private fun awaitNoTask() {
        val end = SystemClock.uptimeMillis() + SETTLE_MILLIS
        while (TASK in run("dumpsys activity activities") && SystemClock.uptimeMillis() < end) {
            SystemClock.sleep(PAUSE_MILLIS)
        }
    }

    fun process(): String = run("pidof $APP")

    fun screen(): Screen {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            automation.clearCache()
        } else {
            // This clears the cache too. Without it, old nodes stay.
            automation.serviceInfo = automation.serviceInfo
        }
        return Screen(automation.windows.map { it.copy() })
    }

    /** The screen after a gesture. A menu and the handle of the cursor say nothing before they appear. */
    fun afterGesture(): Screen {
        SystemClock.sleep(REACTION_MILLIS)
        return settled()
    }

    /** The screen as soon as it stays the same for a moment. */
    fun settled(): Screen {
        val end = SystemClock.uptimeMillis() + SETTLE_MILLIS
        var last = screen()
        while (SystemClock.uptimeMillis() < end) {
            SystemClock.sleep(PAUSE_MILLIS)
            val next = screen()
            if (next == last) return next
            last = next
        }
        return last
    }

    fun await(problem: String, isThere: (Screen) -> Boolean): Screen {
        val screen = waitFor(isThere = isThere)
        check(isThere(screen)) { "$problem. On the screen: ${screen.elements.map { it.label }.distinct()}" }
        return screen
    }

    /** The first screen that [isThere], beginning with the [current] one, or the last one if none comes. */
    fun waitFor(millis: Long = WAIT_MILLIS, current: Screen = settled(), isThere: (Screen) -> Boolean): Screen {
        val end = SystemClock.uptimeMillis() + millis
        var screen = current
        while (!isThere(screen) && SystemClock.uptimeMillis() < end) screen = settled()
        return screen
    }

    fun tap(x: Int, y: Int, millis: Long = TAP_MILLIS) {
        val start = SystemClock.uptimeMillis()
        touch(MotionEvent.ACTION_DOWN, x, y, start)
        SystemClock.sleep(millis)
        touch(MotionEvent.ACTION_UP, x, y, start)
    }

    fun longPress(x: Int, y: Int) = tap(x, y, ViewConfiguration.getLongPressTimeout() + LONGER_MILLIS)

    fun doubleTap(x: Int, y: Int) {
        tap(x, y)
        SystemClock.sleep(TAP_MILLIS)
        tap(x, y)
    }

    fun drag(fromX: Int, fromY: Int, toX: Int, toY: Int) {
        val start = SystemClock.uptimeMillis()
        touch(MotionEvent.ACTION_DOWN, fromX, fromY, start)
        for (step in 1..DRAG_STEPS) {
            SystemClock.sleep(FRAME_MILLIS)
            touch(
                MotionEvent.ACTION_MOVE,
                fromX + (toX - fromX) * step / DRAG_STEPS,
                fromY + (toY - fromY) * step / DRAG_STEPS,
                start,
            )
        }
        // The finger rests before it leaves. Otherwise a list runs on, each time by another distance.
        SystemClock.sleep(REST_MILLIS)
        touch(MotionEvent.ACTION_MOVE, toX, toY, start)
        touch(MotionEvent.ACTION_UP, toX, toY, start)
    }

    private fun touch(action: Int, x: Int, y: Int, start: Long) {
        val event = MotionEvent.obtain(start, SystemClock.uptimeMillis(), action, x.toFloat(), y.toFloat(), 0)
        event.source = InputDevice.SOURCE_TOUCHSCREEN
        automation.injectInputEvent(event, true)
        event.recycle()
    }

    fun type(text: String) = keys.getEvents(text.toCharArray()).forEach { automation.injectInputEvent(it, true) }

    fun press(key: Int, modifiers: Int = 0) {
        val time = SystemClock.uptimeMillis()
        val (keyboard, source) = KeyCharacterMap.VIRTUAL_KEYBOARD to InputDevice.SOURCE_KEYBOARD
        listOf(KeyEvent.ACTION_DOWN, KeyEvent.ACTION_UP).forEach { action ->
            automation.injectInputEvent(KeyEvent(time, time, action, key, 0, modifiers, keyboard, 0, 0, source), true)
        }
    }

    fun copy(text: String) = instrumentation.runOnMainSync { clipboard.setPrimaryClip(ClipData.newPlainText("", text)) }

    /** Before Android 9, nothing empties it; it is empty after the start of the device. */
    fun emptyClipboard() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            instrumentation.runOnMainSync { clipboard.clearPrimaryClip() }
        }
    }

    /** A task of the app in the list of Android. Newer versions write the user id of the app before its name. */
    private val TASK = Regex("""\bA=(\d+:)?${Regex.escape(APP)}[ }]""")

    private const val TAP_MILLIS = 50L
    private const val LONGER_MILLIS = 200L
    private const val PAUSE_MILLIS = 150L
    private const val REACTION_MILLIS = 500L
    const val SETTLE_MILLIS = 5_000L
    private const val WAIT_MILLIS = 20_000L
    private const val STARTS = 4
    private const val DRAG_STEPS = 12
    private const val FRAME_MILLIS = 16L
    private const val REST_MILLIS = 200L
}
