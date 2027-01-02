package net.akazakov.unitcast

import android.app.Activity
import android.content.Intent
import android.os.SystemClock
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Before
import org.junit.Test

/**
 * The gestures that open the menu of the text. It comes from the system and needs its clipboard, so the tests on the
 * JVM do not open it. What the menu offers depends on the device: here the app only has to live on with the same text.
 */
class TextMenuTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val device = UiDevice.getInstance(instrumentation)
    private lateinit var activity: Activity
    private val field
        get() = checkNotNull(device.wait(Until.findObject(By.clazz("android.widget.EditText")), TIMEOUT_MILLIS)) {
            "The field is not on the screen"
        }

    @Before
    fun open() {
        val start = Intent(instrumentation.targetContext, MainActivity::class.java)
        activity = instrumentation.startActivitySync(start.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        device.waitForIdle()
    }

    @After
    fun close() {
        instrumentation.runOnMainSync { activity.finishAndRemoveTask() }
        device.wait(Until.gone(By.pkg(activity.packageName)), TIMEOUT_MILLIS)
    }

    @Test
    fun aLongPressOnTheEmptyField() = check("") { x, y -> longPress(x, y) }

    @Test
    fun aLongPressOnText() = check("12 km in miles") { x, y -> longPress(x, y) }

    @Test
    fun aDoubleTap() = check("12 km in miles") { x, y -> repeat(2) { device.click(x, y) } }

    @Test
    fun tenQuickTaps() = check("12 km in miles") { x, y -> repeat(10) { device.click(x, y) } }

    @Test
    fun aTapOnTheHandleOfTheCursor() = check("12 km in miles") { x, y ->
        device.click(x, y)
        settle()
        // It hangs below the line of the text.
        device.click(x, y + field.visibleBounds.height() / 2)
    }

    /** Makes the [gesture] at a place in the first words of the [query]. */
    private fun check(query: String, gesture: (Int, Int) -> Unit) {
        field.text = query
        device.waitForIdle()
        val bounds = field.visibleBounds
        gesture(bounds.left + bounds.width() / 6, bounds.centerY())
        settle()
        assertEquals(query, field.text.orEmpty())
        assertFalse(activity.isFinishing)
    }

    /** The handle and the menu say nothing when they appear, so the device looks idle before that. */
    private fun settle() {
        SystemClock.sleep(1_000)
        device.waitForIdle()
    }

    private fun longPress(x: Int, y: Int) = device.swipe(x, y, x, y, LONG_PRESS_STEPS)

    private companion object {
        const val TIMEOUT_MILLIS = 10_000L

        /** Each takes 5 ms. */
        const val LONG_PRESS_STEPS = 200
    }
}
