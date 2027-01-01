package net.akazakov.unitcast.ui.theme

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.DeviceConfigurationOverride
import androidx.compose.ui.test.Locales
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.text.intl.Locale
import androidx.compose.ui.text.intl.LocaleList
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.GraphicsMode

/** The font has two forms of some Cyrillic letters. The feature for the common ones works in every language. */
private enum class Forms(val feature: String?) { Bulgarian(null), Common("ss01") }

private class Sample(val language: String, val word: String, val forms: Forms)

/** The same unit in each language. Every word has letters with two forms. */
private val samples = listOf(
    Sample("bg", "килограма", Forms.Bulgarian),
    Sample("ru", "килограммов", Forms.Common),
    Sample("uk", "кілограмів", Forms.Common),
    Sample("uz-Cyrl", "килограмм", Forms.Common),
)

/** The [word] in the style of the theme, in an input field, and in both forms. */
@Composable
private fun Pictures(word: String) = Column {
    val style = MaterialTheme.typography.headlineLarge
    Text(word.inPosterFont(), Modifier.testTag("text"), style = style)
    BasicTextField(rememberTextFieldState(word), Modifier.testTag("field"), textStyle = style)
    val own = posterTypography(LocaleList("bg")).headlineLarge
    Forms.entries.forEach { Text(word, Modifier.testTag(it.name), style = own.copy(fontFeatureSettings = it.feature)) }
}

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class CyrillicTest {
    @get:Rule
    val rule = createComposeRule()

    private var sample by mutableStateOf(samples.first())
    private var languages by mutableStateOf(emptyList<String>())
    private var system by mutableStateOf("en")

    private fun pictureOf(tag: String): List<Int> =
        rule.onNodeWithTag(tag).captureToImage().toPixelMap().buffer.toList()

    private fun show() = rule.setContent {
        DeviceConfigurationOverride(DeviceConfigurationOverride.Locales(LocaleList(system))) {
            UnitcastTheme(languages) { key(sample) { Pictures(sample.word) } }
        }
    }

    private fun assertForms(expected: Forms, vararg languages: String) {
        this.languages = languages.toList()
        rule.waitForIdle()
        val pictures = Forms.entries.associateWith { pictureOf(it.name) }
        val picture = pictures.getValue(expected)
        val case = "${sample.word} for ${this.languages} on $system"
        assertTrue(case, picture.toSet().size > 1)
        assertFalse(case, pictures.values.distinct().size == 1)
        assertTrue("$case: text", pictureOf("text") == picture)
        // The field may be a little larger than its text.
        fun inkOf(picture: List<Int>) = picture.groupingBy { it }.eachCount().filterKeys { it != picture.first() }
        assertEquals("$case: field", inkOf(picture), inkOf(pictureOf("field")))
    }

    @Test
    fun `the first language in Cyrillic decides, at once when it changes`() {
        show()
        for (each in samples) {
            sample = each
            assertForms(Forms.Common)
            assertForms(Forms.Common, "en")
            assertForms(each.forms, each.language)
            assertForms(each.forms, "en", each.language)
            (samples - each).forEach { assertForms(each.forms, each.language, it.language) }
        }
    }

    @Test
    fun `without one, it is the language of the interface`() {
        show()
        for (each in samples) {
            sample = each
            system = each.language
            assertForms(each.forms, "en")
            (samples - each).forEach { assertForms(it.forms, "en", it.language) }
        }
    }

    @Test
    fun `it comes before every other language in Cyrillic, and after all others`() {
        fun locales(language: String, vararg system: String) =
            posterLocales(listOf(language), system.map { Locale(it) }).map { it.toLanguageTag() }
        for (language in samples.map { it.language } + "en") {
            val own = locales(language).single()
            assertEquals(listOf("tr", "ja", own), locales(language, "tr", "ja"))
            assertEquals(listOf("uz-Latn-UZ", own, "uz-Cyrl-UZ"), locales(language, "uz-Latn-UZ", "uz-Cyrl-UZ"))
            samples.forEach { assertEquals(listOf("en-US", own, it.language), locales(language, "en-US", it.language)) }
        }
    }
}
