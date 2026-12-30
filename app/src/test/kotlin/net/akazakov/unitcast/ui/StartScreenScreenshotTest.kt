package net.akazakov.unitcast.ui

import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onRoot
import com.github.takahirom.roborazzi.captureRoboImage
import net.akazakov.unitcast.ui.theme.UnitcastTheme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w400dp-h500dp-mdpi")
class StartScreenScreenshotTest {
    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun light() = capture(name = "light", darkTheme = false)

    @Test
    fun dark() = capture(name = "dark", darkTheme = true)

    private fun capture(name: String, darkTheme: Boolean) {
        // Dynamic colour depends on the system image, so the reference images use the static schemes.
        composeRule.setContent {
            UnitcastTheme(darkTheme = darkTheme, dynamicColor = false) { StartScreen() }
        }

        composeRule.onRoot().captureRoboImage("src/test/screenshots/start_screen_$name.png")
    }
}
