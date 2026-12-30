package net.akazakov.unitcast

import android.content.Context
import android.view.inputmethod.InputMethodManager
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performFirstLinkClick
import androidx.compose.ui.test.performTextInput
import net.akazakov.unitcast.ui.Tags
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf

private const val TIMEOUT_MILLIS = 20_000L

/** The wiring: the real activity, view model and engine. */
@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
class MainActivityTest {
    @get:Rule
    val rule = createAndroidComposeRule<MainActivity>()

    @Test
    fun `the app opens ready to type, answers, and keeps the query when it is recreated`() {
        rule.onNodeWithTag(Tags.FIELD).assertIsFocused()
        val keyboard = rule.activity.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
        assertTrue(shadowOf(keyboard).isSoftInputVisible)

        rule.onNodeWithTag(Tags.FIELD).performTextInput("8 oz")
        rule.waitUntilAtLeastOneExists(hasText("8 ounces"), TIMEOUT_MILLIS)
        rule.onNodeWithTag(Tags.ANSWER).assertTextContains("226.8 g")

        // An unfinished word changes nothing.
        rule.onNodeWithTag(Tags.FIELD).performTextInput(" in lit")
        rule.waitForIdle()
        rule.onNodeWithTag(Tags.ANSWER).assertTextContains("226.8 g")
        rule.onNodeWithTag(Tags.FIELD).performTextInput("ers")
        rule.waitUntilAtLeastOneExists(hasText("0.24 L"), TIMEOUT_MILLIS)

        rule.activityRule.scenario.recreate()
        rule.waitUntilAtLeastOneExists(hasText("0.24 L"), TIMEOUT_MILLIS)
        rule.onNodeWithTag(Tags.FIELD).assertIsFocused()
    }

    @Test
    fun `another reading of a word changes the answer and survives a restart`() {
        rule.onNodeWithTag(Tags.FIELD).performTextInput("8 oz")
        rule.waitUntilAtLeastOneExists(hasText("8 ounces"), TIMEOUT_MILLIS)

        rule.onNodeWithTag(Tags.PARSED).performFirstLinkClick()
        val keyboard = rule.activity.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
        assertTrue("the menu closes the keyboard", shadowOf(keyboard).isSoftInputVisible)
        rule.onNodeWithText("US fluid ounces").performClick()
        rule.waitUntilAtLeastOneExists(hasText("8 US fluid ounces"), TIMEOUT_MILLIS)

        rule.activityRule.scenario.recreate()
        rule.waitUntilAtLeastOneExists(hasText("8 US fluid ounces"), TIMEOUT_MILLIS)
    }
}
