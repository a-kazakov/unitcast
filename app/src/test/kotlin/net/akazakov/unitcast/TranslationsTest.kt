package net.akazakov.unitcast

import android.content.res.XmlResourceParser
import net.akazakov.unitcast.engine.supportedLanguages
import net.akazakov.unitcast.ui.Outcome
import net.akazakov.unitcast.ui.calculated
import net.akazakov.unitcast.ui.outcomeOf
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.util.Locale

/** Lint finds missing texts. This finds missing languages, and examples that are no queries in their language. */
@RunWith(RobolectricTestRunner::class)
class TranslationsTest {
    private val resources get() = RuntimeEnvironment.getApplication().resources

    @Test
    fun `the app has texts and examples in every language of the queries`() {
        supportedLanguages().forEach { language ->
            RuntimeEnvironment.setQualifiers(language)
            assertEquals(language, resources.getString(R.string.language))
            assertExamplesHaveAnswers(language)
        }
    }

    @Test
    @Config(qualifiers = "b+zh+Hant+TW")
    fun `Chinese has texts in both scripts`() {
        assertEquals("zh", resources.getString(R.string.language))
        assertEquals("歷史記錄", resources.getString(R.string.history))
        assertExamplesHaveAnswers("zh")
    }

    @Test
    fun `the settings of Android offer every language`() {
        val offered = mutableListOf<String>()
        resources.getXml(R.xml.locales_config).use { xml ->
            while (xml.next() != XmlResourceParser.END_DOCUMENT) {
                if (xml.eventType == XmlResourceParser.START_TAG && xml.name == "locale") {
                    offered += xml.getAttributeValue("http://schemas.android.com/apk/res/android", "name")
                }
            }
        }
        // Android has older codes for some languages.
        assertEquals(supportedLanguages().map(Locale::forLanguageTag), offered.map(Locale::forLanguageTag))
    }

    private fun assertExamplesHaveAnswers(language: String) =
        resources.getStringArray(R.array.examples).forEach { query ->
            val outcome = outcomeOf(query, calculated(query, language = language))
            assertTrue("$language: $query", outcome is Outcome.Success)
        }
}
