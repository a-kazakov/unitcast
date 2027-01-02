package net.akazakov.unitcast.device

import android.os.SystemClock
import android.util.Log
import android.view.KeyEvent
import org.junit.Test

/**
 * One path through the whole app, like a user would take it: first with a long press on each control, then with a tap.
 * Of controls that look alike, such as the rows of a list or the links, it uses one. It also types some formulas, which
 * must get an answer. After each step, the app must be alive and its log must have no error. A new control gets a step
 * here.
 */
class ScenarioTest {
    private var end = Long.MAX_VALUE
    private var screen = Screen()

    @Test
    fun useTheWholeApp() {
        step("open the app") { Phone.open() }
        await("the field") { it.field != null }
        val start = SystemClock.uptimeMillis()
        end = start + LONGEST_MILLIS
        useEverything(Phone::longPress, "5 ft + 8 cm")
        useEverything(Phone::tap, "120 km / 2 h")
        Log.i(TAG, "The scenario took ${SystemClock.uptimeMillis() - start} ms")
    }

    private fun useEverything(gesture: (Element) -> Unit, formula: String) {
        val example = mainScreen(gesture)
        type(formula)
        use("Clear", gesture)
        meanings(gesture)
        history(gesture, example)
        settings(gesture)
        use("Clear", gesture)
    }

    /** Returns the example that it has used. */
    private fun mainScreen(gesture: (Element) -> Unit): String {
        use("the field", gesture) { it.field }
        await("an example") { it.ofEmptyField.isNotEmpty() }
        val example = screen.ofEmptyField.first().label
        use(example, gesture)
        use("the answer", Phone::longPress) { it.answer }
        use("Number only", gesture)
        use("the answer", Phone::tap) { it.answer }
        use("Clear", gesture)
        use("a unit above the keyboard", gesture) { it.ofEmptyField.lastOrNull() }
        use("Clear", gesture)
        return example
    }

    private fun meanings(gesture: (Element) -> Unit) {
        type("3 pounds")
        use("pounds", gesture)
        use("GBP", gesture)
    }

    private fun history(gesture: (Element) -> Unit, example: String) {
        use("More options", gesture)
        use("History", gesture)
        use("Clear", gesture)
        use("Undo", gesture)
        use(example, gesture)
    }

    private fun settings(gesture: (Element) -> Unit) {
        use("More options", gesture)
        use("Settings", gesture)
        use("Update exchange rates", gesture)
        use("Add language", gesture)
        use("the search", gesture) { it.field }
        use("a language", gesture) { screen -> screen.controls.firstOrNull { it.label != "Back" } }
        use("Remove", gesture) { screen -> screen.controls.lastOrNull { it.label.startsWith("Remove") } }
        use("On-device language model", Phone::tap)
        use("On-device language model", Phone::longPress)
        use("Back", gesture) { it.backFrom("No phrases since the start of the app") }
        use("About", gesture)
        use("Licences", gesture)
        if (hasBrowser) {
            await("the browser") { !it.isInFront }
            press("Back in the browser", KeyEvent.KEYCODE_BACK)
        }
        // The app may not get touches yet, but a key waits for it.
        await("the page About") { it.isInFront && it.backFrom("Source code") != null }
        press("Back in the app", KeyEvent.KEYCODE_BACK)
        use("Back", gesture) { it.backFrom("Languages") }
    }

    private fun type(formula: String) {
        step("type $formula") { Phone.type(formula) }
        await("an answer to $formula") { it.field?.text == formula && it.answer != null }
        press("Enter", KeyEvent.KEYCODE_ENTER)
    }

    private fun press(name: String, key: Int) = step(name) { Phone.press(key) }

    /** Waits for a control and uses it. */
    private fun use(name: String, gesture: (Element) -> Unit, find: (Screen) -> Element? = { it.control(name) }) {
        await(name) { it.isInFront && find(it) != null }
        step(name) { gesture(checkNotNull(find(screen))) }
    }

    private fun step(name: String, action: () -> Unit) {
        action()
        val problems = Phone.log.takeProblems()
        check(problems.isEmpty()) { "After $name: ${problems.joinToString("\n  ")}" }
        Log.i(TAG, "$name: $screen")
    }

    /** Reads the screen until it [is right][isRight] and stays the same, so nothing moves under the finger. */
    private fun await(name: String, isRight: (Screen) -> Boolean) {
        val last = SystemClock.uptimeMillis() + WAIT_MILLIS
        do {
            check(SystemClock.uptimeMillis() < end) { "The scenario takes longer than $LONGEST_MILLIS ms, at $name" }
            val before = screen
            screen = Phone.screen()
            if (screen == before && isRight(screen)) return
        } while (SystemClock.uptimeMillis() < last)
        error("There is no $name. On the screen: $screen")
    }

    /** The examples and then the units, both of which change, or nothing while the field has a text. */
    private val Screen.ofEmptyField: List<Element>
        get() = if (control("Clear") == null) controls.filter { it.label != "More options" } else emptyList()

    /** The arrow of the page with this [text]. */
    private fun Screen.backFrom(text: String): Element? = control("Back")?.takeIf { shows(text) }

    private companion object {
        const val TAG = "Unitcast"
        const val LONGEST_MILLIS = 120_000L
        const val WAIT_MILLIS = 15_000L

        val hasBrowser by lazy {
            val view = "-a android.intent.action.VIEW -d https://example.org"
            "No activity" !in Phone.run("cmd package resolve-activity --brief $view")
        }
    }
}
