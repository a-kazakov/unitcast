package net.akazakov.unitcast.ui.theme

import androidx.compose.material3.ColorScheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import net.akazakov.unitcast.R
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.awt.Font

/** What small text needs, see https://www.w3.org/TR/WCAG22/#contrast-minimum. */
private const val TEXT_CONTRAST = 4.5f

@RunWith(RobolectricTestRunner::class)
class ThemeTest {
    private val resources get() = RuntimeEnvironment.getApplication().resources

    @Test
    fun `every text can be read on everything that is below it`() {
        mapOf("light" to LightColors, "dark" to DarkColors).forEach { (name, scheme) ->
            textsOf(scheme).forEach { (what, colors) ->
                val (text, below) = colors
                val contrast = contrastOf(text, below)
                assertTrue("$name, $what: $contrast", contrast >= TEXT_CONTRAST)
            }
        }
    }

    private fun textsOf(scheme: ColorScheme): Map<String, Pair<Color, Color>> = with(scheme) {
        val surfaces = mapOf(
            "surface" to surface,
            "low" to surfaceContainerLow,
            "container" to surfaceContainer,
            "high" to surfaceContainerHigh,
            "highest" to surfaceContainerHighest,
        )
        val texts = mapOf(
            "text" to onSurface,
            "note" to onSurfaceVariant,
            "primary" to primary,
            "answer" to onPrimaryContainer,
            "error" to error,
        )
        val onSurfaces = surfaces.flatMap { (below, surface) ->
            texts.map { (what, color) -> "$what on $below" to (color to surface) }
        }
        onSurfaces.toMap() + mapOf(
            "primary button" to (onPrimary to primary),
            "primary container" to (onPrimaryContainer to primaryContainer),
            "secondary container" to (onSecondaryContainer to secondaryContainer),
            "tertiary container" to (onTertiaryContainer to tertiaryContainer),
            "example" to (secondary to surfaceContainerLow),
            "mark of an error" to (error to errorContainer),
            "error container" to (onErrorContainer to errorContainer),
            "message" to (inverseOnSurface to inverseSurface),
            "action of a message" to (inversePrimary to inverseSurface),
        )
    }

    /** What a sign needs, see https://www.w3.org/TR/WCAG22/#non-text-contrast. */
    @Test
    fun `the sign of a rounded number can be seen, but it is paler than a note`() {
        listOf(LightColors, DarkColors).forEach { scheme ->
            val contrast = contrastOf(scheme.outline, scheme.surface)
            assertTrue("$contrast", contrast >= 3f)
            assertTrue("$contrast", contrast < contrastOf(scheme.onSurfaceVariant, scheme.surface) * 0.8f)
        }
    }

    @Test
    fun `an example is calmer than the title above it`() = listOf(LightColors, DarkColors).forEach { scheme ->
        val title = contrastOf(scheme.onSurface, scheme.surface)
        assertTrue(contrastOf(scheme.secondary, scheme.surfaceContainerLow) < title * 0.9f)
    }

    private fun contrastOf(one: Color, other: Color): Float {
        val (dark, light) = listOf(one.luminance(), other.luminance()).sorted()
        return (light + 0.05f) / (dark + 0.05f)
    }

    @Test
    fun `the empty window has the colour of the light surface`() = assertWindowIs(LightColors.surface)

    @Test
    @Config(qualifiers = "night")
    fun `the empty window has the colour of the dark surface`() = assertWindowIs(DarkColors.surface)

    private fun assertWindowIs(color: Color) = assertEquals(color.toArgb(), resources.getColor(R.color.surface, null))

    @Test
    fun `the app knows the letters of its font`() {
        val font = resources.openRawResource(R.font.sofia_sans_extra_condensed)
            .use { Font.createFont(Font.TRUETYPE_FONT, it) }
        val wrong = (Char.MIN_VALUE..Char.MAX_VALUE)
            .filter { it.isLetter() && isInPosterFont(it) && !font.canDisplay(it) }
        assertEquals(emptyList<Char>(), wrong)
        assertTrue("0123456789.,−+×÷/^()→∞≈°%$€£¥µ²³".all(font::canDisplay))
    }

    private fun wordsOf(text: String) = text.systemWords().map { text.substring(it) }

    @Test
    fun `a word is never in two fonts`() {
        listOf("226.8 g", "5 ft 9.29 in", "Größe", "20 años", "100 €").forEach {
            assertEquals(it, emptyList<String>(), wordsOf(it))
        }
        assertEquals(listOf("كم"), wordsOf("5 كم + 3 km"))
        assertEquals(listOf("キロは何マイル"), wordsOf("100キロは何マイル"))
        assertEquals(listOf("피트를", "로"), wordsOf("5피트를 cm로"))
    }

    @Test
    fun `a word ends where the script changes, so every unit in Latin letters is in the poster font`() {
        assertEquals(listOf("を", "に"), wordsOf("5 lbをkgに"))
        assertEquals(listOf("في", "و"), wordsOf("5 kmفي 3 وcm"))
        assertEquals(listOf("किमी"), wordsOf("5 kmकिमी"))
    }

    @Test
    fun `Czech letters with accents and Greek letters are in the font`() =
        listOf("Žluťoučký kůň", "Αθήνα").forEach { assertEquals(it, emptyList<String>(), wordsOf(it)) }

    @Test
    fun `a Vietnamese word with two accents on a letter brings the words around it along`() =
        assertEquals(listOf("Quy", "đổi", "hoặc", "tính"), wordsOf("Quy đổi hoặc tính 5"))

    @Test
    fun `a Kazakh word with a letter that the font does not have is whole in the other font`() =
        assertEquals(listOf("сағат", "минут"), wordsOf("5 сағат 3 минут"))

    @Test
    fun `Hindi vowel signs stay with their letters`() = assertEquals(listOf("फुट", "इंच"), wordsOf("5 फुट 3 इंच"))
}
