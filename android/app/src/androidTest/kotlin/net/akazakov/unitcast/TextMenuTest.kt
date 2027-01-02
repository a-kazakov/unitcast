package net.akazakov.unitcast

import android.os.SystemClock
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Before
import org.junit.Rule
import org.junit.Test

/**
 * The gestures that open the menu of the text. It comes from the system and needs its clipboard, so the tests on the
 * JVM do not open it. What the menu offers depends on the device: here the app only has to live on with the same text.
 */
class TextMenuTest {
    @get:Rule
    val app = OpenedApp()
    private val device get() = app.device

    @Before
    fun open() = app.open()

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
        device.click(x, y + app.field.visibleBounds.height() / 2)
    }

    /** Makes the [gesture] at a place in the first words of the [query]. */
    private fun check(query: String, gesture: (Int, Int) -> Unit) {
        app.field.text = query
        device.waitForIdle()
        val bounds = app.field.visibleBounds
        gesture(bounds.left + bounds.width() / 6, bounds.centerY())
        settle()
        assertEquals(query, app.field.text.orEmpty())
        assertFalse(app.activity.isFinishing)
    }

    /** The handle and the menu say nothing when they appear, so the device looks idle before that. */
    private fun settle() {
        SystemClock.sleep(1_000)
        device.waitForIdle()
    }

    private fun longPress(x: Int, y: Int) = device.swipe(x, y, x, y, LONG_PRESS_STEPS)

    private companion object {
        /** Each takes 5 ms. */
        const val LONG_PRESS_STEPS = 200
    }
}
