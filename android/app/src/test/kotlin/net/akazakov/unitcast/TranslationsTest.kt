package net.akazakov.unitcast

import android.content.res.XmlResourceParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.util.Locale

/** They have to fit on a phone. */
private const val MOST_EXAMPLES = 7

/** Lint finds missing texts. This finds missing languages, and too many examples. */
@RunWith(RobolectricTestRunner::class)
class TranslationsTest {
    private val resources get() = RuntimeEnvironment.getApplication().resources

    @Test
    fun `the app has texts and examples in every language of the queries`() {
        supportedLanguages().forEach { language ->
            RuntimeEnvironment.setQualifiers(language)
            assertEquals(language, resources.getString(R.string.language))
            assertExamplesFit()
        }
    }

    @Test
    @Config(qualifiers = "b+zh+Hant+TW")
    fun `Chinese has texts in both scripts`() {
        assertEquals("zh", resources.getString(R.string.language))
        assertEquals("歷史記錄", resources.getString(R.string.history))
        assertExamplesFit()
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

    private fun assertExamplesFit() {
        val examples = resources.getStringArray(R.array.examples)
        assertTrue(examples.size in 1..MOST_EXAMPLES)
    }
}
