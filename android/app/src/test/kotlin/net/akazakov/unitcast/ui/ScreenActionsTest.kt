package net.akazakov.unitcast.ui

import android.content.ClipboardManager
import android.content.Context
import android.os.SystemClock
import androidx.activity.BackEventCompat
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedDispatcher
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.platform.InterceptPlatformTextInput
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsNotFocused
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextRange
import net.akazakov.unitcast.R
import net.akazakov.unitcast.bindings.Span
import net.akazakov.unitcast.calculation.PickedReading
import net.akazakov.unitcast.data.HistoryEntry
import net.akazakov.unitcast.ui.theme.UnitcastTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w412dp-h915dp-mdpi")
class ScreenActionsTest {
    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()
    private val screen = ScreenRobot(rule)
    private val events = mutableListOf<String>()
    private val actions = ScreenActions(
        onDone = { events += "done" },
        onClear = { events += "clear" },
        onCopy = { events += "copy ${it.key}" },
        onPick = { events += "pick ${it.encoded()}" },
        onShowHistory = { events += "history" },
        onOpen = { events += "open ${it.text}" },
        onClearHistory = {
            events += "clear history"
            val before = screen.state
            screen.state = before.copy(history = emptyList())
            val restore = {
                events += "restore history"
                screen.state = before
            }
            restore
        },
    )

    @Test
    fun `a screen reader names the exact form after the main answer`() {
        screen.show(rootForm, 310, actions = actions)
        val answer = rule.onNodeWithTag(Tags.ANSWER)
        answer.assertContentDescriptionEquals("Approximately 0.8660254038", "Exact value: √3/2")
        answer.assertTextEquals("≈0.8660254038", "√3/2")
        answer.performClick()
        assertEquals("0.8660254038", copied())
    }

    @Test
    fun `a tap copies the number and announces it`() {
        screen.show(ounces, 310, actions = actions)
        val pound = rule.onNodeWithText("0.5 lb")
        pound.performClick()
        assertEquals("0.5", copied())
        pound.assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "Copied"))
        assertEquals(listOf("copy pound"), events)
    }

    @Test
    fun `a long press offers all ways to copy, and each is a use of the unit`() {
        screen.show(result("1234567.891 m in km"), 310, actions = actions)
        val ways = listOf(
            "Number only" to "1234.57",
            "Number with units" to "1234.57 km",
            "Formatted" to "1,234.57 km",
            "10 digits" to "1234.567891",
        )
        ways.forEachIndexed { index, (name, text) ->
            screen.longPress(rule.onNodeWithTag(Tags.ANSWER))
            screen.waitForWays(ways.size)
            rule.onAllNodesWithTag(Tags.COPY)[index].assertTextEquals(text, name).performClick()
            assertEquals(text, copied())
            rule.onNodeWithTag(Tags.COPY).assertDoesNotExist()
        }
        assertEquals(List(ways.size) { "copy kilometer" }, events)
        rule.onNodeWithTag(Tags.FIELD).assertIsFocused()
    }

    @Test
    fun `the menu shows only the beginning of a long number, and copies all of it`() {
        val root = result("sqrt(2)")
        screen.show(root, 310, actions = actions)
        // Nothing but its digits tells this answer from its number, so the menu waits for them.
        screen.longPress(rule.onNodeWithTag(Tags.ANSWER))
        screen.waitForWays(3)
        rule.onAllNodesWithTag(Tags.COPY)[1].assertTextEquals("1.4142135624", "10 decimal places")
        rule.onAllNodesWithTag(Tags.COPY)[2]
            .assertTextEquals("1.414213562373095…", "100 digits").performClick()
        assertEquals(root.answers.first().preciseCopies().last().text, copied())
        assertEquals(101, copied().length)
        assertEquals(1, events.size)
    }

    /** Opens the menu with every way to copy on a small phone, and returns where its lines are. */
    private fun openLongestMenu(): List<Rect> {
        screen.show(result("200 turns in radians"), 310, actions = actions)
        screen.longPress(rule.onNodeWithTag(Tags.ANSWER))
        screen.waitForWays(6)
        val names = listOf(
            "1256.637061" to "Number only",
            "400π" to "Exact value",
            "1256.637061 rad" to "Number with units",
            "1,256.637061 rad" to "Formatted",
            "1256.6370614359" to "10 decimal places",
            "1256.637061435917…" to "100 digits",
        )
        val ways = rule.onAllNodesWithTag(Tags.COPY)
        names.forEachIndexed { index, (text, name) -> ways[index].assertTextEquals(text, name) }
        return ways.fetchSemanticsNodes().map { it.boundsInRoot }
    }

    @Test
    @Config(qualifiers = "w360dp-h640dp-mdpi")
    fun `the longest menu fits on a small phone, and its second line copies the exact value`() {
        val lines = openLongestMenu()
        assertTrue("$lines", lines.all { it.height > 0 } && lines.last().bottom <= 640)
        rule.onAllNodesWithTag(Tags.COPY)[1].performClick()
        assertEquals("400π", copied())
    }

    @Test
    @Config(qualifiers = "w360dp-h640dp-mdpi", fontScale = 2f)
    fun `with a large font it scrolls to its last line`() {
        openLongestMenu()
        rule.onAllNodesWithTag(Tags.COPY)[5].performScrollTo().assertIsDisplayed().performClick()
        assertEquals(101, copied().length)
    }

    @Test
    fun `if no more digits can be had, a long press copies like a tap`() {
        screen.show(result("2 + 2"), 310, actions = actions)
        screen.longPress(rule.onNodeWithTag(Tags.ANSWER))
        rule.waitUntil { events.isNotEmpty() }
        rule.onNodeWithTag(Tags.COPY).assertDoesNotExist()
        assertEquals("4", copied())
    }

    @Test
    fun `every answer of the list has a menu of its own, and back closes it`() {
        screen.show(ounces, 310, actions = actions)
        screen.longPress(rule.onNodeWithText("0.5 lb"))
        rule.onAllNodesWithTag(Tags.COPY).assertCountEquals(2)
        rule.onNodeWithText("0.5").assertExists()
        back()
        rule.onNodeWithTag(Tags.COPY).assertDoesNotExist()
        assertEquals(emptyList<String>(), events)
    }

    @Test
    fun `without a choice, a long press copies like a tap`() {
        val complex = result("(3 + 4i) * (1 - 2i)")
        screen.show(complex, 310, actions = actions)
        screen.longPress(rule.onNodeWithTag(Tags.ANSWER))
        // Another thread finds out first that there are no more digits to offer.
        rule.waitUntil(5_000) { events.isNotEmpty() }
        rule.onNodeWithTag(Tags.COPY).assertDoesNotExist()
        assertEquals("11 - 2i", copied())
        assertEquals(1, events.size)
    }

    @Test
    fun `a moment has formats for other programs`() {
        val moment = result("dec 30 2026 19:50 UTC in Tokyo")
        screen.show(moment, 310, actions = actions)
        val ways = listOf(
            "Formatted" to moment.answers.first().text,
            "ISO 8601" to "2026-12-31T04:50:00+09:00",
            "ISO 8601 in UTC" to "2026-12-30T19:50:00Z",
            "Unix time" to "1798660200",
        )
        ways.forEachIndexed { index, (name, text) ->
            screen.longPress(rule.onNodeWithTag(Tags.ANSWER))
            rule.onAllNodesWithTag(Tags.COPY).assertCountEquals(ways.size)
            rule.onAllNodesWithTag(Tags.COPY)[index].assertTextContains(name).performClick()
            assertEquals(text, copied())
        }
        rule.onNodeWithTag(Tags.ANSWER).performClick()
        assertEquals(ways.first().second, copied())
    }

    @Test
    fun `TalkBack says what a tap and a long press do`() {
        screen.show(ounces, 310, actions = actions)
        listOf(Tags.ANSWER, Tags.OPTION).forEach { tag ->
            val actions = rule.onAllNodesWithTag(tag).onFirst().fetchSemanticsNode().config
            assertEquals("Copy", actions[SemanticsActions.OnClick].label)
            assertEquals("Ways to copy", actions[SemanticsActions.OnLongClick].label)
        }
    }

    /** Each menu is open when the finger touches an answer. */
    @Test
    fun `the touch that closes a menu does nothing else, and the next one does`() {
        screen.show(ounces, 310, actions = actions)
        val menus = listOf(
            Tags.PAGE to { screen.openPages() },
            Tags.READING to { screen.openReadings() },
            Tags.COPY to { screen.longPress(rule.onNodeWithText("0.5 lb")) },
        )
        val touched = listOf(rule.onNodeWithTag(Tags.ANSWER), rule.onNodeWithContentDescription("Clear"))
        menus.forEach { (item, open) ->
            touched.forEach { button ->
                open()
                rule.onAllNodesWithTag(item).onFirst().assertExists()
                button.performClick()
                rule.onNodeWithTag(item).assertDoesNotExist()
            }
        }
        assertEquals(emptyList<String>(), events)
        assertEquals("8 oz", screen.field.text.toString())
        touched.forEach { it.performClick() }
        assertEquals(listOf("copy gram", "clear"), events)
    }

    /** The window of the menu may learn of the touch first, and then the menu is closed when the screen gets it. */
    @Test
    fun `a touch belongs to the menu even if the menu has closed before`() {
        val guard = MenuGuard()
        val menu = MenuState(guard)
        val at = SystemClock.uptimeMillis()
        guard.onOpen(menu)
        guard.onTouchOutside()
        guard.onLeave(menu)
        assertTrue(guard.closesMenu(at))
        assertFalse(guard.closesMenu(SystemClock.uptimeMillis() + 1))
    }

    private fun copied(): String {
        val clipboard = rule.activity.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        return clipboard.primaryClip?.getItemAt(0)?.text.toString()
    }

    @Test
    fun `every answer is one button that ends with an icon, and its text stays clear of it`() {
        val longest = with(moment) { Result(text, parsed, words, answers.take(1) + answers, today.minusDays(9)) }
        screen.show(longest, 310, actions = actions)
        listOf(Tags.ANSWER, Tags.OPTION).forEach { tag ->
            val answer = rule.onAllNodesWithTag(tag).onFirst()
                .assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Button))
            val place = answer.fetchSemanticsNode().boundsInRoot
            val inside = rule.onAllNodes(hasAnyAncestor(hasTestTag(tag)), useUnmergedTree = true).fetchSemanticsNodes()
            assertTrue(inside.none { SemanticsActions.OnClick in it.config })
            // 12 dp of padding, the icon of 20 dp and 12 dp between them.
            assertTrue(inside.all { it.boundsInRoot.right <= place.right - 44 })
        }
        screen.assertNothingIsClipped()
        rule.onNodeWithTag(Tags.ANSWER).performClick()
        rule.onNodeWithTag(Tags.ANSWER)
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "Copied"))
    }

    @Test
    fun `an ambiguous word offers its readings`() {
        screen.show(ounces, 310, actions = actions)
        screen.openReadings()
        rule.onNode(hasTestTag(Tags.READING).and(hasText("ounces"))).assertIsSelected()
        rule.onNodeWithText("US fluid ounces").performClick()
        assertEquals(listOf("pick 2:4:1*fluid-ounce^1"), events)
        rule.onNodeWithTag(Tags.READING).assertDoesNotExist()
    }

    @Test
    fun `a name shared by several places offers all, each by its full name`() {
        screen.show(birmingham, 310, actions = actions)
        rule.onNodeWithTag(Tags.WORD).assertTextEquals("Birmingham, United Kingdom")
        screen.openReadings()
        rule.onNode(hasTestTag(Tags.READING).and(hasText("Birmingham, United Kingdom"))).assertIsSelected()
        rule.onNodeWithText("Birmingham, Alabama").performClick()
        assertEquals(listOf("pick 5:15:@Birmingham, Alabama"), events)
    }

    @Test
    fun `a destination has no menu, and an answer for each place`() {
        screen.show(result("now in Birmingham"), 310, actions = actions)
        rule.onNodeWithTag(Tags.WORD).assertDoesNotExist()
        rule.onNodeWithTag(Tags.PARSED).assertTextContains("now at time zone Birmingham", substring = true)
        rule.onNodeWithTag(Tags.ANSWER).assertTextContains("Birmingham, United Kingdom", substring = true)
        rule.onNodeWithTag(Tags.OPTION).assertTextContains("Birmingham, Alabama", substring = true)
    }

    @Test
    fun `the answers for all meanings of a target scroll, and none is left out`() {
        val dollars = result("100 eur in dollars")
        screen.show(dollars, 420, actions = actions)
        val shown = screen.options.size
        assertTrue("$shown of ${dollars.answers.size}", shown in 3..<dollars.answers.size - 1)
        dollars.answers.drop(1).forEach { answer ->
            val text = ShownText(answer.label, answer.roundedAt).text
            rule.onNodeWithTag(Tags.OPTIONS).performScrollToNode(hasText(text))
        }
        val last = dollars.answers.last()
        rule.onNode(hasTestTag(Tags.OPTION).and(hasText(ShownText(last.label, last.roundedAt).text))).performClick()
        assertEquals(listOf("copy ${last.key}"), events)
        // The next query starts at the top.
        screen.state = ScreenState(result("20 eur in dollars"))
        rule.waitForIdle()
        rule.onAllNodesWithTag(Tags.OPTION).onFirst().assertTextContains("AUD", substring = true)
    }

    @Test
    @Config(qualifiers = "w800dp-h384dp-land-mdpi")
    fun `in a low window, every meaning of a target can still be reached`() = assertMeaningsCanBeReached(keyboard = 200)

    @Test
    @Config(qualifiers = "w640dp-h360dp-land-mdpi", fontScale = 2f)
    fun `it can with a large font too`() = assertMeaningsCanBeReached(keyboard = 200)

    @Test
    @Config(qualifiers = "w360dp-h400dp-mdpi")
    fun `it can in the bottom half of a split screen too`() = assertMeaningsCanBeReached(keyboard = 230)

    /** Each answer gets the height of a full touch target above the keyboard when the list has scrolled to it. */
    private fun assertMeaningsCanBeReached(keyboard: Int) {
        val queries = listOf("100 eur in dollars", "now in Birmingham").map(::result)
        screen.show(queries.first(), keyboard, actions = actions)
        val window = rule.onAllNodes(isRoot()).onFirst().fetchSemanticsNode().boundsInRoot
        queries.forEach { query ->
            screen.state = ScreenState(query)
            rule.waitForIdle()
            query.answers.drop(1).forEach { answer ->
                val text = hasText(ShownText(answer.label, answer.roundedAt).text)
                rule.onNodeWithTag(Tags.OPTIONS).performScrollToNode(text)
                val row = rule.onNode(hasTestTag(Tags.OPTION) and text).fetchSemanticsNode().boundsInRoot
                assertTrue("${answer.text}: $row", row.height >= 47 && row.bottom <= window.bottom - keyboard)
            }
        }
    }

    @Test
    fun `w, a week in English and a preposition in Polish, offers what the query would say`() {
        val query = "1w2d"
        screen.show(result(query, languages = listOf("en", "pl")), 310, actions = actions)
        screen.openReadings()
        rule.onNode(hasTestTag(Tags.READING).and(hasText("1 week + 2 days"))).assertIsSelected()
        rule.onNodeWithText("1 × 2 days").performClick()
        val pick = checkNotNull(PickedReading.decoded(events.single().removePrefix("pick ")))
        val calculation = calculated(query, listOf(pick), languages = listOf("en", "pl"))
        assertEquals("1 × 2 days", (outcomeOf(query, calculation) as Outcome.Success).result.parsed.text)
    }

    @Test
    fun `back closes the readings`() {
        screen.show(ounces, 310, actions = actions)
        screen.openReadings()
        back()
        rule.onNodeWithTag(Tags.READING).assertDoesNotExist()
        rule.onNodeWithTag(Tags.PARSED).assertExists()
    }

    @Test
    fun `while the model works there is a sign, and back ends the work but leaves the keyboard`() {
        var cancels = 0
        screen.show(ounces, 310, actions = ScreenActions(onCancel = { cancels++ }))
        screen.state = screen.state.copy(isAsking = true, isStale = true)
        rule.onNodeWithTag(Tags.ASKING).assertExists()
        rule.onNodeWithTag(Tags.PARSED).assertDoesNotExist()
        rule.onNodeWithTag(Tags.ANSWER).assertIsNotEnabled()
        rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() }
        assertEquals(1, cancels)
        // Before Android 13, the keyboard would get the key first.
        val guard = MenuGuard().apply { cancel = { cancels++ } }
        val down = KeyEvent(
            android.view.KeyEvent(android.view.KeyEvent.ACTION_DOWN, android.view.KeyEvent.KEYCODE_BACK),
        )
        val up = KeyEvent(android.view.KeyEvent(android.view.KeyEvent.ACTION_UP, android.view.KeyEvent.KEYCODE_BACK))
        assertTrue(guard.onKeyBeforeKeyboard(down) && guard.onKeyBeforeKeyboard(up))
        assertEquals(2, cancels)
        guard.cancel = null
        assertFalse(guard.onKeyBeforeKeyboard(up))
    }

    @Test
    fun `the model's formula has a sign`() {
        screen.show(interpreted, 310, actions = actions)
        rule.onNodeWithContentDescription("Interpreted on the device").assertExists()
        rule.onNodeWithTag(Tags.PARSED).assertTextEquals("1 pound → kilograms")
        screen.state = screen.state.copy(result = result("1 lb in kg"))
        rule.onNodeWithTag(Tags.INTERPRETED).assertDoesNotExist()
    }

    @Test
    fun `a query from the history returns to the field`() {
        screen.show(ounces, 310, actions = actions)
        rule.onNodeWithTag(Tags.HISTORY).assertDoesNotExist()
        rule.openPage(R.string.history)
        rule.onNodeWithTag(Tags.FIELD).assertDoesNotExist()
        rule.onAllNodesWithTag(Tags.HISTORY).onFirst().performClick()
        rule.onNodeWithTag(Tags.HISTORY_SCREEN).assertDoesNotExist()
        rule.onNodeWithTag(Tags.FIELD).assertTextEquals("240 miles at 60 mph").assertIsFocused()
        assertEquals(listOf("history", "open 240 miles at 60 mph"), events)
    }

    @Test
    fun `back and the arrow close the history, and Clear stays there`() {
        screen.show(ounces, 310, actions = actions)
        rule.openPage(R.string.history)
        rule.onNodeWithText("Clear").performClick()
        rule.onNodeWithTag(Tags.HISTORY_SCREEN).assertExists()
        back()
        rule.onNodeWithTag(Tags.HISTORY_SCREEN).assertDoesNotExist()
        rule.onNodeWithTag(Tags.FIELD).assertTextEquals("8 oz").assertIsFocused()
        rule.openPage(R.string.history)
        rule.onNodeWithContentDescription("Back").performClick()
        rule.onNodeWithTag(Tags.FIELD).assertIsFocused()
        assertEquals(listOf("history", "clear history", "history"), events)
    }

    @Test
    fun `for a few seconds, Undo brings a cleared history back`() {
        screen.show(ounces, 0, actions = actions)
        rule.openPage(R.string.history)
        rule.onNodeWithText("Clear").performClick()
        rule.onNodeWithTag(Tags.HISTORY).assertDoesNotExist()
        rule.onNodeWithText("Undo").performClick()
        assertEquals(earlier, screen.state.history)
        assertEquals(listOf("history", "clear history", "restore history"), events)
        rule.onNodeWithText("Undo").assertDoesNotExist()

        rule.onNodeWithText("Clear").performClick()
        rule.mainClock.advanceTimeBy(9_000)
        rule.onNodeWithText("Undo").assertExists()
        rule.mainClock.advanceTimeBy(3_000)
        rule.onNodeWithText("Undo").assertDoesNotExist()
        assertEquals(emptyList<HistoryEntry>(), screen.state.history)
    }

    @Test
    fun `the back gesture shows the main screen, and the history stays when it is cancelled`() {
        screen.show(ounces, 310, actions = actions)
        rule.openPage(R.string.history)
        val dispatcher = rule.activity.onBackPressedDispatcher
        fun gesture(step: OnBackPressedDispatcher.() -> Unit) {
            rule.runOnUiThread { dispatcher.step() }
            rule.waitForIdle()
        }
        gesture { dispatchOnBackStarted(BackEventCompat(0f, 100f, 0f, BackEventCompat.EDGE_LEFT)) }
        gesture { dispatchOnBackProgressed(BackEventCompat(90f, 100f, 0.5f, BackEventCompat.EDGE_LEFT)) }
        rule.onNodeWithTag(Tags.HISTORY_SCREEN).assertExists()
        rule.onNodeWithTag(Tags.FIELD).assertExists().assertIsNotFocused()
        gesture { dispatchOnBackCancelled() }
        rule.onNodeWithTag(Tags.HISTORY_SCREEN).assertExists()
        rule.onNodeWithTag(Tags.FIELD).assertDoesNotExist()
        gesture { dispatchOnBackStarted(BackEventCompat(0f, 100f, 0f, BackEventCompat.EDGE_LEFT)) }
        gesture { dispatchOnBackProgressed(BackEventCompat(90f, 100f, 0.5f, BackEventCompat.EDGE_LEFT)) }
        back()
        rule.onNodeWithTag(Tags.HISTORY_SCREEN).assertDoesNotExist()
        rule.onNodeWithTag(Tags.FIELD).assertIsFocused()
    }

    private fun back() {
        rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() }
        rule.waitForIdle()
    }

    @Test
    fun `a unit is added to the end, with a space only where it is needed`() {
        listOf("50" to "50 USD", "50 " to "50 USD", "50 BRL" to "50 BRL USD", "5 km/" to "5 km/USD").forEach {
            val field = TextFieldState(it.first)
            field.typeUnit("USD")
            assertEquals(it.second, field.text.toString())
            assertEquals(TextRange(it.second.length), field.selection)
        }
    }

    @Test
    fun `a unit in an empty field waits for its number`() {
        screen.show(null, 310, units = unitsAt("", usesOf("BRL", "USD")))
        rule.onNodeWithText("BRL").performClick()
        rule.onNodeWithTag(Tags.FIELD).performTextInput("50")
        assertEquals("50 BRL", screen.field.text.toString())
        rule.onNodeWithText("USD").performClick()
        assertEquals("50 BRL USD", screen.field.text.toString())
    }

    /** A new connection drops what the user types while it is being made. */
    @OptIn(ExperimentalComposeUiApi::class)
    @Test
    fun `an error comes and goes without a new connection to the keyboard`() {
        var connections = 0
        var problem by mutableStateOf<Problem?>(null)
        val field = TextFieldState("5 oo")
        rule.setContent {
            InterceptPlatformTextInput({ request, next ->
                connections++
                next.startInputMethod(request)
            }) {
                UnitcastTheme(emptyList()) {
                    QueryField(field, problem, MaterialTheme.typography.titleLarge, isCompact = true, MenuGuard(), {}, {
                    }, {}, {})
                }
            }
        }
        rule.onNodeWithTag(Tags.FIELD).performClick()
        rule.waitForIdle()
        assertEquals(1, connections)
        problem = Problem("5 oo", Span(2, 4), Problem.Kind.UnknownWord)
        rule.waitForIdle()
        problem = null
        rule.waitForIdle()
        assertEquals(1, connections)
    }

    @Test
    fun `in the history the longer text gets the space that the shorter one leaves`() {
        val query = "9.99 usd/mo over 12 months"
        val date = "December 30, 2026, 6:00 am UTC"
        val entries = listOf(HistoryEntry(query, "119.88 USD"), HistoryEntry("3 pm Tokyo", date))
        rule.setContent { UnitcastTheme(emptyList()) { HistoryScreen(entries, {}, { {} }, {}) } }
        listOf(query, date).forEach { text ->
            val layouts = mutableListOf<TextLayoutResult>()
            rule.onNodeWithText(ShownText(text).text, useUnmergedTree = true)
                .performSemanticsAction(SemanticsActions.GetTextLayoutResult) { assertTrue(it(layouts)) }
            assertFalse(text, layouts.single().isLineEllipsized(0))
        }
    }

    @Test
    fun `clear and done`() {
        screen.show(moment, 310, actions = actions)
        rule.onNodeWithTag(Tags.FIELD).performImeAction()
        rule.onNodeWithContentDescription("Clear").performClick()
        assertEquals("", screen.field.text.toString())
        assertEquals(listOf("done", "clear"), events)
    }

    @Test
    fun `old answers are dimmed without an error, and cannot be copied`() {
        screen.show(ounces, 310, actions = actions)
        screen.state = screen.state.copy(isStale = true)
        rule.onNodeWithTag(Tags.PARSED).assertTextEquals("8 ounces")
        rule.onNodeWithTag(Tags.FIELD).assert(SemanticsMatcher.keyNotDefined(SemanticsProperties.Error))
        rule.onNodeWithTag(Tags.ANSWER).assertIsNotEnabled()
        rule.onAllNodesWithTag(Tags.OPTION).onFirst().assertIsNotEnabled()
    }

    @Test
    fun `an error is named and the old answers cannot be copied`() {
        screen.show(ounces, 310, actions = actions)
        val problem = Problem("8 oz", Span(2, 4), Problem.Kind.UnknownWord)
        screen.state = screen.state.copy(problem = problem, isStale = true)
        rule.onNodeWithTag(Tags.PARSED).assertTextEquals("Unknown word")
        rule.onNodeWithTag(Tags.FIELD).assert(SemanticsMatcher.expectValue(SemanticsProperties.Error, "Unknown word"))
        rule.onNodeWithTag(Tags.ANSWER).assertIsNotEnabled()
    }
}
