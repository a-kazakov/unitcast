package net.akazakov.unitcast.ui

import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performFirstLinkClick
import com.github.takahirom.roborazzi.captureRoboImage
import net.akazakov.unitcast.parser.core.Span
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

    @Test fun small_phone_font_200() = capture("small_phone_font_200") { show(long, 260, 2f) }

    @Test fun empty() = capture("empty") { show(null, 260) }

    @Test fun error() = capture("error") {
        show(ounces, 260)
        state = state.copy(problem = Problem("8 oz", Span(2, 4), Problem.Kind.UnknownWord))
    }

    @Test
    fun readings() = capture("readings") {
        show(ounces, 260)
        rule.onNodeWithTag(Tags.PARSED).performFirstLinkClick()
    }

    @Test
    @Config(qualifiers = "w412dp-h915dp-mdpi")
    fun phone_keys() = capture("phone_keys") { show(moment, 310) }

    @Test
    @Config(qualifiers = "w640dp-h360dp-land-mdpi")
    fun landscape() = capture("landscape") { show(francs, 200) }

    @Test
    @Config(qualifiers = "w640dp-h360dp-land-mdpi")
    fun landscape_font_200() = capture("landscape_font_200") { show(long, 200, 2f) }

    @Test
    @Config(qualifiers = "w1280dp-h800dp-land-mdpi")
    fun tablet() = capture("tablet") { show(francs, 380) }

    private fun capture(name: String, prepare: ScreenRobot.() -> Unit) {
        screen.prepare()
        rule.waitForIdle()
        rule.mainClock.autoAdvance = false
        rule.onAllNodes(isRoot()).onFirst().captureRoboImage("src/test/screenshots/$name.png")
    }
}
