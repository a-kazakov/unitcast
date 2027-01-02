package net.akazakov.unitcast.device

import android.content.res.Resources
import org.junit.Assert.assertEquals
import org.junit.Test

/** The menu of the text, which comes from the system: with and without a text, and with and without a clipboard. */
class FieldTest {
    @Test
    fun theEmptyField() = everyGesture("")

    @Test
    fun theEmptyFieldWithAFilledClipboard() = everyGesture("", "1 mi")

    @Test
    fun aFilledField() = everyGesture(QUERY)

    @Test
    fun aFilledFieldWithAFilledClipboard() = everyGesture(QUERY, "1 mi")

    @Test
    fun copyAndPaste() = move(QUERY, android.R.string.copy)

    @Test
    fun cutAndPaste() = move(QUERY, android.R.string.cut)

    @Test
    fun copyAndPasteInBothDirections() = move(MIXED, android.R.string.copy)

    @Test
    fun cutAndPasteInBothDirections() = move(MIXED, android.R.string.cut)

    @Test
    fun anAnswer() {
        start("123+4", null)
        Phone.await("There is no answer") { screen -> screen.elements.any { it.text == "127" } }
        expectNone(problemsAfter("an answer"))
    }

    private fun everyGesture(text: String, clipboard: String? = null) {
        val gestures = listOf<Pair<String, () -> Unit>>(
            "a long press" to { use(Gesture.LongPress) },
            "a double tap" to { use(Gesture.DoubleTap) },
            "two taps, the second one on the handle of the cursor" to {
                use(Gesture.Tap)
                Phone.afterGesture()
                useHandle()
            },
            "ten quick taps" to { Phone.settled().field?.let { field -> repeat(MANY) { tap(field) } } },
        )
        val problems = gestures.flatMap { (name, gesture) ->
            start(text, clipboard)
            gesture()
            val now = Phone.afterGesture().field?.text
            val changed = listOf("""The text is "$now" after $name on "$text"""").filter { now != text }
            (problemsAfter("$name on \"$text\"") + changed).ifEmpty {
                // Now there may be a menu and a selection.
                gesture()
                problemsAfter("$name on \"$text\", two times")
            }
        }
        expectNone(problems)
    }

    /** Takes the whole [text] away with this [action] and puts it back from the clipboard. */
    private fun move(text: String, action: Int) {
        start("", text)
        use(Gesture.LongPress)
        choose(android.R.string.paste)
        awaitText(text)
        Phone.copy("something else")
        use(Gesture.LongPress)
        choose(android.R.string.selectAll)
        choose(action)
        if (action == android.R.string.cut) {
            awaitText("")
            use(Gesture.LongPress)
        } else {
            // Another text, so that only the clipboard can bring this one back.
            Enter("1").perform(Phone.settled())
            awaitText("1")
            use(Gesture.LongPress)
            choose(android.R.string.selectAll)
        }
        choose(android.R.string.paste)
        awaitText(text)
        expectNone(problemsAfter("the clipboard"))
    }

    private fun start(text: String, clipboard: String?) {
        if (clipboard == null) Phone.emptyClipboard() else Phone.copy(clipboard)
        Phone.openAnew()
        Phone.log.takeProblems()
        if (text.isNotEmpty()) Enter(text).perform(Phone.settled())
        awaitText(text)
    }

    /** Uses the field, also below an open menu as long as its text is free. */
    private fun use(gesture: Gesture) {
        val screen = Phone.settled()
        Touch(gesture, screen.field ?: return).perform(screen)
    }

    /** It hangs below the text. */
    private fun useHandle() {
        val screen = Phone.settled()
        val (x, _) = screen.field?.touchPoint() ?: return
        val y = screen.field?.bounds?.bottom ?: return
        Phone.tap(x, y)
    }

    private fun choose(action: Int) {
        val name = Resources.getSystem().getString(action)
        fun Screen.item() = controls.lastOrNull { it.label.equals(name, ignoreCase = true) }

        // What the system suggests for a text may push an item to the second page, behind the last button.
        val first = Phone.afterGesture()
        if (first.item() == null) first.menu()?.last()?.let(::tap)
        val problem = "The menu ${first.menu().orEmpty()} has no $name"
        tap(checkNotNull(Phone.await(problem) { it.item() != null }.item()))
    }

    private fun tap(control: Element) = checkNotNull(control.touchPoint()).let { (x, y) -> Phone.tap(x, y) }

    private fun awaitText(text: String) {
        val screen = Phone.await("The field does not get \"$text\"") { it.field?.text == text }
        assertEquals(text, screen.field?.text)
    }

    private fun problemsAfter(what: String): List<String> {
        Phone.afterGesture()
        val logged = Phone.log.takeProblems()
        val found = listOf("The app has ended").filter { Phone.log.takeEnd() } + logged
        return if (found.isEmpty()) found else listOf(found.joinToString("\n  ", postfix = "\n  after $what"))
    }

    private companion object {
        const val MANY = 10

        /** Each has a word in the middle: on a sign, a long press only sets the cursor. */
        const val QUERY = "12 kilometers in miles"

        /** The letters in the middle come from two alphabets and are no words. */
        const val MIXED = "12 kilometers אבג دذر 5 miles"
    }
}
