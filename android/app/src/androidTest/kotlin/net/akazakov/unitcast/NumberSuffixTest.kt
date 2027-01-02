package net.akazakov.unitcast

import android.view.KeyEvent
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextReplacement
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.test.platform.app.InstrumentationRegistry
import net.akazakov.unitcast.ui.Tags
import org.junit.Rule
import org.junit.Test

class NumberSuffixTest {
    @get:Rule
    val rule = createAndroidComposeRule<MainActivity>()

    @Test
    fun switchingBetweenMetersAndMillionsKeepsTheKeyboard() {
        val field = rule.onNodeWithTag(Tags.FIELD)
        field.performClick().performTextReplacement("2 m in ft")
        checkAnswer("6.56")

        openMenu("meters")
        reading("2,000,000").performClick()
        checkAnswer("166,666.67")

        openMenu("2,000,000")
        reading("meters").performClick()
        checkAnswer("6.56")

        openMenu("meters")
        InstrumentationRegistry.getInstrumentation().sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
        checkAnswer("6.56")
    }

    private fun reading(name: String) = rule.onNode(hasTestTag(Tags.READING) and hasText(name))

    private fun openMenu(selected: String) {
        rule.onNodeWithTag(Tags.WORD).performClick()
        reading(selected).assertIsSelected()
        rule.onNodeWithTag(Tags.FIELD).assertIsFocused()
    }

    private fun checkAnswer(amount: String) {
        val answer = hasTestTag(Tags.ANSWER) and hasText(amount, substring = true)
        rule.waitUntil(15_000) {
            rule.onAllNodes(answer).fetchSemanticsNodes().isNotEmpty() &&
                rule.onAllNodesWithTag(Tags.READING).fetchSemanticsNodes().isEmpty() &&
                rule.runOnUiThread {
                    val root = rule.activity.window.decorView
                    ViewCompat.getRootWindowInsets(root)?.isVisible(WindowInsetsCompat.Type.ime()) == true
                }
        }
        rule.onNode(answer).assertIsDisplayed()
        rule.onNodeWithTag(Tags.FIELD).assertTextEquals("2 m in ft").assertIsFocused()
    }
}
