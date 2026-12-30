package net.akazakov.unitcast.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.dp
import net.akazakov.unitcast.ui.theme.UnitcastTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
class FittingTextTest {
    @get:Rule
    val rule = createComposeRule()

    /** With real densities, the lines of some widths broke differently than when the size was chosen. */
    @Test
    @Config(qualifiers = "w411dp-h915dp-420dpi")
    fun `the whole formula is visible at every width`() {
        val formulas = listOf(false, true).map { is24Hour ->
            result("(next Friday at 2:15 UTC - now) at (14 USD/h + 2 EUR/day)", is24Hour = is24Hour).parsed.text
        }
        var width by mutableIntStateOf(0)
        var formula by mutableIntStateOf(0)
        lateinit var layout: TextLayoutResult
        rule.setContent {
            UnitcastTheme(dynamicColor = false) {
                Box(Modifier.size(width.dp, 48.dp)) {
                    val text = AnnotatedString(ShownText(formulas[formula]).text)
                    FittingText(text, MaterialTheme.typography.bodyLarge, onTextLayout = { layout = it })
                }
            }
        }
        val cut = formulas.indices.flatMap { index ->
            (280..411).filter {
                width = it
                formula = index
                rule.waitForIdle()
                layout.hasVisualOverflow
            }
        }
        assertEquals(emptyList<Int>(), cut)
    }
}
