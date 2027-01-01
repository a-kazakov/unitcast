package net.akazakov.unitcast.ui.theme

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.text.intl.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

private const val WORD = "дюймов"

/** The font has Bulgarian letters, and the usual Cyrillic ones only for Russian. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class CyrillicTest {
    @get:Rule
    val rule = createComposeRule()

    private var languages by mutableStateOf(emptyList<String>())

    private fun pictureOf(tag: String): List<Int> =
        rule.onNodeWithTag(tag).captureToImage().toPixelMap().buffer.toList()

    /** The word in the style of the theme, in a field for input, and as it looks for a Russian and for a Bulgarian. */
    private fun show() = rule.setContent {
        UnitcastTheme(languages) {
            val style = MaterialTheme.typography.headlineLarge
            Column {
                Text(WORD.inPosterFont(), Modifier.testTag("text"), style = style)
                BasicTextField(rememberTextFieldState(WORD), Modifier.testTag("field"), textStyle = style)
                listOf("ru", "bg").forEach { language ->
                    val own = posterTypography(posterLocales(listOf(language), emptyList())).headlineLarge
                    Text(WORD, Modifier.testTag(language), style = own)
                }
            }
        }
    }

    private fun assertUsual(vararg languages: String) = assertLettersAreThoseOf("ru", languages.toList())

    private fun assertBulgarian(vararg languages: String) = assertLettersAreThoseOf("bg", languages.toList())

    private fun assertLettersAreThoseOf(language: String, all: List<String>) {
        languages = all
        rule.waitForIdle()
        val (russian, bulgarian) = pictureOf("ru") to pictureOf("bg")
        assertTrue(russian.toSet().size > 1)
        assertFalse(russian == bulgarian)
        val expected = if (language == "ru") russian else bulgarian
        assertTrue("$all: text", pictureOf("text") == expected)
        // The field may be a little larger than its text.
        fun inkOf(picture: List<Int>) = picture.groupingBy { it }.eachCount().filterKeys { it != picture.first() }
        assertEquals("$all: field", inkOf(expected), inkOf(pictureOf("field")))
    }

    @Test
    @Config(qualifiers = "en-rUS")
    fun `the first language in Cyrillic decides, at once when it changes`() {
        show()
        assertUsual()
        assertUsual("en")
        assertUsual("en", "ru")
        assertUsual("ru", "bg")
        assertBulgarian("bg", "ru")
        assertBulgarian("en", "bg")
        listOf("uk", "be", "kk", "ky", "mn", "mk", "sr").forEach { assertUsual(it, "bg") }
    }

    @Test
    @Config(qualifiers = "bg")
    fun `without one, it is the language of the interface`() {
        show()
        assertBulgarian("en")
        assertUsual("en", "ru")
    }

    @Test
    @Config(qualifiers = "uk")
    fun `so the letters are the usual ones in Ukrainian too`() {
        show()
        assertUsual("en")
    }

    @Test
    fun `it goes before every other language in Cyrillic, and after all others`() {
        fun locales(language: String, vararg system: String) =
            posterLocales(listOf(language), system.map { Locale(it) }).map { it.toLanguageTag() }
        assertEquals(listOf("en-US", "ru", "bg-BG"), locales("en", "en-US", "bg-BG"))
        assertEquals(listOf("tr", "ja", "ru"), locales("tr", "tr", "ja"))
        assertEquals(listOf("sr-Latn-RS", "ru", "sr-RS"), locales("sr", "sr-Latn-RS", "sr-RS"))
        assertEquals(listOf("de", "bg", "ru-RU"), locales("bg", "de", "ru-RU"))
    }
}
