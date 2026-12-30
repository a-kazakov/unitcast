package net.akazakov.unitcast.ui

import androidx.compose.ui.test.DeviceConfigurationOverride
import androidx.compose.ui.test.FontScale
import androidx.compose.ui.test.ForcedSize
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.then
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import net.akazakov.unitcast.ui.theme.UnitcastTheme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class StartScreenTest {
    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun `name and tagline are shown`() {
        composeRule.setContent { UnitcastTheme { StartScreen() } }

        composeRule.onNodeWithText("unitcast").assertIsDisplayed()
        composeRule.onNodeWithText("One-line calculator and unit converter").assertIsDisplayed()
    }

    @Test
    fun `text stays reachable in a small window with a font scale of two`() {
        composeRule.setContent {
            DeviceConfigurationOverride(
                DeviceConfigurationOverride.ForcedSize(DpSize(320.dp, 200.dp)) then
                    DeviceConfigurationOverride.FontScale(2f),
            ) {
                UnitcastTheme { StartScreen() }
            }
        }

        composeRule
            .onNodeWithText("One-line calculator and unit converter")
            .performScrollTo()
            .assertIsDisplayed()
    }
}
