package net.akazakov.unitcast.ui

import android.view.KeyEvent
import android.view.View
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.requiredWidth
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.requestFocus
import androidx.compose.ui.unit.dp
import net.akazakov.unitcast.R
import net.akazakov.unitcast.ui.theme.UnitcastTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** The ways to the history and the settings, in a menu and as two buttons. */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w412dp-h915dp-mdpi")
class PageButtonsTest {
    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()
    private val screen = ScreenRobot(rule)
    private val menu get() = rule.onNodeWithContentDescription("More options")

    @Test
    fun `the menu opens both pages, and the query is still there afterwards`() {
        screen.show(ounces, 310)
        listOf("History" to Tags.HISTORY_SCREEN, "Settings" to Tags.SETTINGS_SCREEN).forEach { (name, page) ->
            menu.performClick()
            rule.onNodeWithText(name).performClick()
            rule.onNodeWithTag(page).assertExists()
            rule.onNodeWithTag(Tags.PAGE).assertDoesNotExist()
            back()
            rule.onNodeWithTag(Tags.FIELD).assertTextEquals("8 oz").assertIsFocused()
            assertClosed()
        }
    }

    @Test
    @Config(qualifiers = "w841dp-h701dp-land-mdpi")
    fun `two buttons open both pages, even with a query`() {
        screen.show(ounces, 330)
        listOf("History" to Tags.HISTORY_SCREEN, "Settings" to Tags.SETTINGS_SCREEN).forEach { (name, page) ->
            rule.onNodeWithContentDescription(name).performClick()
            rule.onNodeWithTag(page).assertExists()
            back()
            rule.onNodeWithTag(Tags.FIELD).assertTextEquals("8 oz").assertIsFocused()
        }
    }

    @Test
    fun `back and a second click on the button close the menu, and the field keeps the focus`() {
        screen.show(null, 310)
        listOf<() -> Unit>(::back, { menu.performClick() }).forEach { close ->
            menu.performClick()
            rule.onAllNodesWithTag(Tags.PAGE).assertCountEquals(2)
            rule.onAllNodesWithTag(Tags.PAGE)[0].assertTextEquals("History").assertHeightIsAtLeast(48.dp)
            rule.onAllNodesWithTag(Tags.PAGE)[1].assertTextEquals("Settings").assertHeightIsAtLeast(48.dp)
            rule.onNodeWithTag(Tags.FIELD).assertIsFocused()
            close()
            assertClosed()
            rule.onNodeWithTag(Tags.FIELD).assertIsFocused()
        }
    }

    /** Before Android 13, the keyboard takes this key if nothing else has taken it before. */
    @Test
    fun `the back key closes the menu before the keyboard gets it`() {
        screen.show(ounces, 310)
        assertFalse(backBeforeKeyboard())
        menu.performClick()
        rule.onAllNodesWithTag(Tags.PAGE).assertCountEquals(2)
        assertTrue(backBeforeKeyboard())
        assertClosed()
        rule.onNodeWithTag(Tags.FIELD).assertIsFocused()
        assertFalse(backBeforeKeyboard())
    }

    /** Whether the app takes the key. */
    private fun backBeforeKeyboard(): Boolean = listOf(KeyEvent.ACTION_DOWN, KeyEvent.ACTION_UP).map { action ->
        rule.runOnUiThread {
            rule.activity.window.decorView.dispatchKeyEventPreIme(KeyEvent(action, KeyEvent.KEYCODE_BACK))
        }.also { rule.waitForIdle() }
    }.all { it }

    @Test
    fun `only a menu that is opened with a physical keyboard gets its keys, which choose a page`() {
        screen.show(ounces)
        menu.performClick()
        assertFalse(menuGetsKeys())
        menu.performClick()
        // The first key that the user presses ends the touch mode in the same way.
        rule.runOnUiThread { rule.activity.window.decorView.requestFocusFromTouch() }
        menu.requestFocus().performKeyInput { pressKey(Key.Enter) }
        assertTrue(menuGetsKeys())
        rule.runOnUiThread { menuWindow().requestFocusFromTouch() }
        rule.onAllNodesWithTag(Tags.PAGE)[0].assertIsFocused()
        press(KeyEvent.KEYCODE_DPAD_DOWN)
        rule.onAllNodesWithTag(Tags.PAGE)[1].assertIsFocused()
        press(KeyEvent.KEYCODE_ENTER)
        rule.onNodeWithTag(Tags.SETTINGS_SCREEN).assertExists()
        rule.onNodeWithTag(Tags.PAGE).assertDoesNotExist()
    }

    private fun menuWindow(): View =
        (rule.onAllNodesWithTag(Tags.PAGE)[0].fetchSemanticsNode().root as ViewRootForTest).view.rootView

    private fun menuGetsKeys(): Boolean {
        val params = menuWindow().layoutParams as WindowManager.LayoutParams
        return params.flags and WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE == 0
    }

    /** Sends the key to the window of the menu, as the system does. */
    private fun press(code: Int) {
        val window = menuWindow()
        listOf(KeyEvent.ACTION_DOWN, KeyEvent.ACTION_UP).forEach { action ->
            rule.runOnUiThread { window.dispatchKeyEvent(KeyEvent(action, code)) }
            rule.waitForIdle()
        }
    }

    @Test
    fun `TalkBack says whether the menu is open`() {
        screen.show(null)
        fun action(expand: Boolean) = menu.fetchSemanticsNode().config
            .getOrNull(if (expand) SemanticsActions.Expand else SemanticsActions.Collapse)?.action
        assertNull(action(expand = false))
        assertTrue(rule.runOnUiThread { checkNotNull(action(expand = true)).invoke() })
        rule.onAllNodesWithTag(Tags.PAGE).assertCountEquals(2)
        assertNotNull(action(expand = false))
        assertNull(action(expand = true))
    }

    @Test
    @Config(qualifiers = "w412dp-h915dp-mdpi")
    fun `the menu is at the edge of the window`() = checkEdge(isMirrored = false)

    @Test
    @Config(qualifiers = "ar-rEG-ldrtl-w412dp-h915dp-mdpi")
    fun `the menu is at the edge of a mirrored window`() = checkEdge(isMirrored = true)

    private fun checkEdge(isMirrored: Boolean) {
        screen.show(null)
        val name = RuntimeEnvironment.getApplication().getString(R.string.more_options)
        val button = rule.onNodeWithContentDescription(name)
        button.performClick()
        val row = button.fetchSemanticsNode().boundsInRoot
        rule.onAllNodesWithTag(Tags.PAGE).fetchSemanticsNodes().forEach { item ->
            val left = item.positionOnScreen.x
            val right = left + item.size.width
            assertTrue("$left..$right", left >= 8 && right <= 412 - 8)
            assertTrue("$left..$right", if (isMirrored) left < row.left else right > row.right)
            assertTrue(item.positionOnScreen.y >= row.bottom)
        }
    }

    /** A window that the user resizes, without a new activity. */
    @Test
    @Config(qualifiers = "w841dp-h915dp-mdpi")
    fun `a wider window closes the menu, and it stays closed`() {
        var width by mutableStateOf(411.dp)
        val field = TextFieldState("8 oz")
        rule.setContent {
            UnitcastTheme(listOf("en")) {
                Box(Modifier.requiredWidth(width)) {
                    UnitcastContent(ScreenState(ounces, languages = listOf("en")), field, ScreenActions())
                }
            }
        }
        menu.performClick()
        rule.onAllNodesWithTag(Tags.PAGE).assertCountEquals(2)
        width = 841.dp
        rule.onNodeWithTag(Tags.PAGE).assertDoesNotExist()
        menu.assertDoesNotExist()
        listOf("Clear", "History", "Settings").forEach { rule.onNodeWithContentDescription(it).assertExists() }
        rule.onNodeWithTag(Tags.FIELD).assertTextEquals("8 oz").assertIsFocused()
        width = 411.dp
        assertClosed()
        assertEquals("8 oz", field.text.toString())
    }

    private fun assertClosed() {
        rule.onNodeWithTag(Tags.PAGE).assertDoesNotExist()
        menu.assertExists()
    }

    private fun back() {
        rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() }
        rule.waitForIdle()
    }
}
