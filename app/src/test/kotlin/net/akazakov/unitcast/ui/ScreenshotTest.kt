package net.akazakov.unitcast.ui

import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import com.github.takahirom.roborazzi.ExperimentalRoborazziApi
import com.github.takahirom.roborazzi.captureRoboImage
import com.github.takahirom.roborazzi.captureScreenRoboImage
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w360dp-h640dp-mdpi")
class ScreenshotTest {
    @get:Rule
    val rule = createComposeRule()
    private val screen = ScreenRobot(rule)

    @Test fun small_phone_keyboard() = capture("small_phone_keyboard") { show(francs, 260) }

    @Test fun small_phone_dark() = capture("small_phone_dark") { show(ounces, 0, dark = true) }

    @Test
    @Config(fontScale = 2f)
    fun small_phone_font_200() = capture("small_phone_font_200") { show(long, 260) }

    @Test fun empty() = capture("empty") { show(null, 260) }

    @Test fun error() = capture("error") {
        show(ounces, 260)
        field.edit { append(" in litter") }
        state = state.after(outcomeOf("8 oz in litter", calculated("8 oz in litter")))
    }

    @Test fun dimmed() = capture("dimmed") {
        show(ounces, 260)
        state = state.copy(isStale = true)
        field.edit { append(" in li") }
    }

    @Test
    fun readings() = captureWindows("readings") {
        show(ounces, 260)
        openReadings()
    }

    @Test
    @Config(qualifiers = "w360dp-h400dp-mdpi")
    fun readings_split() = captureWindows("readings_split") {
        show(ounces, 230)
        openReadings()
    }

    @Test fun history() = capture("history") {
        show(ounces, 0)
        rule.onNodeWithContentDescription("History").performClick()
    }

    @Test
    @Config(qualifiers = "w412dp-h915dp-mdpi")
    fun phone_keys() = capture("phone_keys") { show(moment, 310) }

    @Test
    @Config(qualifiers = "w640dp-h360dp-land-mdpi")
    fun landscape() = capture("landscape") { show(francs, 200) }

    @Test
    @Config(qualifiers = "w640dp-h360dp-land-mdpi", fontScale = 2f)
    fun landscape_font_200() = capture("landscape_font_200") { show(long, 200) }

    @Test
    @Config(qualifiers = "w1280dp-h800dp-land-mdpi")
    fun tablet() = capture("tablet") { show(francs, 380) }

    /** With the menus, which have windows of their own. */
    @OptIn(ExperimentalRoborazziApi::class)
    private fun captureWindows(name: String, prepare: ScreenRobot.() -> Unit) {
        screen.prepare()
        rule.mainClock.advanceTimeBy(1_000)
        captureScreenRoboImage("src/test/screenshots/$name.png")
    }

    private fun capture(name: String, prepare: ScreenRobot.() -> Unit) {
        screen.prepare()
        rule.waitForIdle()
        rule.mainClock.autoAdvance = false
        rule.onAllNodes(isRoot()).onFirst().captureRoboImage("src/test/screenshots/$name.png")
    }
}
