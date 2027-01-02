package net.akazakov.unitcast

import android.graphics.Rect
import android.os.SystemClock
import android.view.View
import android.view.accessibility.AccessibilityNodeInfo
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.runner.lifecycle.ActivityLifecycleMonitorRegistry
import androidx.test.runner.lifecycle.Stage
import androidx.test.uiautomator.By
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test

private const val QUERY = "5 km in miles"
private const val MOST_EXAMPLES = 20

/** The whole screen with a real keyboard, in a normal and in a short window. */
class EmptyFieldTest {
    @get:Rule
    val app = OpenedApp()
    private val device get() = app.device
    private val instrumentation = InstrumentationRegistry.getInstrumentation()

    /** What a user of TalkBack meets on the screen. */
    private data class Part(val text: String, val place: Rect, val isButton: Boolean, val isLive: Boolean)

    @Before
    fun open() {
        device.setOrientationNatural()
        app.open()
        awaitKeyboard(true)
        await("There are no examples") { chips().isNotEmpty() }
    }

    @After
    fun turnBack() {
        device.setOrientationNatural()
        device.unfreezeRotation()
    }

    /** The JVM test `ExamplesTest` covers taps on and between the examples. */
    @Test
    fun theKeyboardAndTheWindowMoveWithTheExamples() {
        val few = settledChips()
        device.pressBack()
        val closing = samples { chips() }
        awaitKeyboard(false)
        val many = settledChips()
        assertTrue("The field has lost the focus", app.field.isFocused)
        app.field.click()
        val opening = samples { chips() }
        awaitKeyboard(true)
        assertEquals(few, settledChips())
        (closing + opening).flatten().forEach { assertTrue("$it moves", it in few || it in many) }

        // A closed keyboard stays closed after a turn. If it opens late, it takes the place of the examples.
        closeKeyboard()
        device.setOrientationLandscape()
        awaitKeyboard(false)
        assertTrue("There are no examples without the keyboard", settledChips().isNotEmpty())
        app.field.click()
        awaitKeyboard(true)
        settledChips()
        device.setOrientationNatural()
        awaitKeyboard(true)
        assertEquals(few, settledChips())
        assertTrue("The field has lost the focus", app.field.isFocused)
    }

    @Test
    fun theKeyboardAndTheWindowMoveWithAnAnswer() {
        enter()
        device.pressBack()
        val closing = samples { queryParts() }
        awaitKeyboard(false)
        checkQuery()
        app.field.click()
        val opening = samples { queryParts() }
        awaitKeyboard(true)
        checkQuery()
        (closing + opening).forEach { assertEquals("$it", 3, it.size) }

        device.setOrientationLandscape()
        awaitKeyboard(true)
        checkQuery()
        closeKeyboard()
        checkQuery()
        app.field.click()
        awaitKeyboard(true)
        checkQuery()
        device.setOrientationNatural()
        awaitKeyboard(true)
        checkQuery()
        assertEquals(QUERY, app.field.text)
    }

    /** Says what is on the screen if it fails. */
    private fun await(what: String, isThere: () -> Boolean) = try {
        net.akazakov.unitcast.await(what, isThere)
    } catch (failure: AssertionError) {
        throw AssertionError("$what. On the screen: ${parts().filter { it.text.isNotEmpty() }}", failure)
    }

    private fun enter() {
        app.field.text = QUERY
        checkQuery()
    }

    /** The query, the parsed line and the main answer are whole and above the keyboard. */
    private fun checkQuery() {
        await("The query, the formula and the answer are not all there") { queryParts().size == 3 }
        val parts = settled { queryParts() }
        val end = freeEnd()
        parts.forEach { assertTrue("$it is not above $end", it.place.height() > 0 && it.place.bottom <= end) }
        // In a short window the field is shorter than its touch area, which reaches over the line below it.
        val (field, formula, answer) = parts.map { it.place }
        assertTrue("$parts", field.centerY() < formula.top && !Rect.intersects(formula, answer))
        assertTrue("The field has lost the focus", app.field.isFocused)
    }

    /** The examples when nothing moves any more: whole rows between the field and the units. */
    private fun settledChips(): List<Part> {
        val chips = settled { chips() }
        val end = freeEnd()
        // In a short window the field is shorter than its touch area, which reaches over the line below it.
        val field = app.field.visibleBounds.centerY()
        assertTrue("${chips.size} examples", chips.size <= MOST_EXAMPLES)
        chips.forEach { assertTrue("$it", it.place.top > field && it.place.bottom <= end) }
        val lowest = (LOWEST_CHIP * instrumentation.targetContext.resources.displayMetrics.density).toInt()
        chips.forEach { assertTrue("$it is cut off", it.place.height() >= lowest) }
        chips.forEachIndexed { index, one ->
            chips.drop(index + 1).forEach { assertFalse("$one, $it", Rect.intersects(one.place, it.place)) }
        }
        return chips
    }

    private fun chips(): List<Part> = parts().filter { it.isButton && it.text.isNotEmpty() }

    /** The field, the formula and the main answer, which TalkBack reads when it changes. */
    private fun queryParts(): List<Part> {
        val all = parts()
        return listOfNotNull(all.find { it.text == QUERY }, all.find { ARROW in it.text }, all.find { it.isLive })
    }

    /** Everything on the screen but the units, which are in a row that scrolls. */
    private fun parts(): List<Part> {
        val parts = mutableListOf<Part>()
        fun add(node: AccessibilityNodeInfo) {
            // Without the refresh an old Android gives the places that it has kept from an earlier screen.
            if (!node.refresh() || (node.isScrollable && node.className != FIELD)) return
            val isLive = node.liveRegion != View.ACCESSIBILITY_LIVE_REGION_NONE
            // The name of a button is the text inside it. Its own place is larger than what the user sees.
            val isButton = node.isClickable && node.className != FIELD
            val text = node.text ?: if (isButton) node.children().firstNotNullOfOrNull { it.text } else null
            val seen = if (isButton && text != null) node.children().find { it.className == BUTTON } else node
            // Read while the screen changes: the chip is there, but not yet all that is in it.
            if (seen == null) return
            val place = Rect().also(seen::getBoundsInScreen)
            parts += Part(text?.toString().orEmpty().plain(), place, isButton, isLive)
            node.children().forEach(::add)
        }
        instrumentation.uiAutomation.rootInActiveWindow?.let(::add)
        return parts
    }

    /** A chip has no line break before "pm", the query in the field has an ordinary space there. */
    private fun String.plain() = replace(Regex("""\p{Z}"""), " ")

    private fun AccessibilityNodeInfo.children() = (0 until childCount).mapNotNull(::getChild)

    /** What [read] finds while something moves. */
    private fun <T> samples(read: () -> T): List<T> {
        val end = SystemClock.uptimeMillis() + MOVE_MILLIS
        return generateSequence { read() }.takeWhile { SystemClock.uptimeMillis() < end }.toList()
    }

    /** What [read] finds as soon as it has been the same for some time. */
    private fun <T> settled(read: () -> T): T {
        var last = read()
        await("The screen does not come to rest") {
            SystemClock.sleep(REST_MILLIS)
            val now = read()
            (now == last).also { last = now }
        }
        return last
    }

    /** Waits until the keyboard has been so for some time: a slow one closes late. */
    private fun awaitKeyboard(isShown: Boolean) {
        var since = SystemClock.uptimeMillis()
        await("The keyboard is there: ${!isShown}") {
            val isRight = app.isKeyboardShown() == isShown && (keyboardHeight() > 0) == isShown
            val now = SystemClock.uptimeMillis()
            if (!isRight) since = now
            now - since >= KEYBOARD_REST_MILLIS
        }
    }

    /** Back is for the keyboard, and must not leave the app. */
    private fun closeKeyboard() {
        device.pressBack()
        awaitKeyboard(false)
        assertEquals(instrumentation.targetContext.packageName, device.currentPackageName)
    }

    private fun keyboardHeight(): Int = insets { getInsets(WindowInsetsCompat.Type.ime()).bottom }

    /** Where the keyboard or the bar of the system begins. */
    private fun freeEnd(): Int = device.displayHeight -
        insets { getInsets(WindowInsetsCompat.Type.ime() or WindowInsetsCompat.Type.systemBars()).bottom }

    /** What the window of the app knows about the keyboard and the bars of the system. */
    private fun insets(read: WindowInsetsCompat.() -> Int): Int {
        var value = 0
        instrumentation.runOnMainSync {
            val activity =
                ActivityLifecycleMonitorRegistry.getInstance().getActivitiesInStage(Stage.RESUMED).firstOrNull()
            value = activity?.window?.decorView?.let(ViewCompat::getRootWindowInsets)?.read() ?: 0
        }
        return value
    }

    private companion object {
        const val ARROW = '→'
        const val FIELD = "android.widget.EditText"
        const val BUTTON = "android.widget.Button"

        /** In dp, a little less than the height of a chip, because its edges are rounded to pixels. */
        const val LOWEST_CHIP = 33
        const val MOVE_MILLIS = 1_500L
        const val REST_MILLIS = 400L
        const val KEYBOARD_REST_MILLIS = 1_000L
    }
}
