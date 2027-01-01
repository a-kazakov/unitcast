package net.akazakov.unitcast

import android.content.res.XmlResourceParser
import android.icu.util.ULocale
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
import java.util.Currency
import java.util.Locale

/** They have to fit on a phone. */
private const val MOST_EXAMPLES = 7

private val resources get() = RuntimeEnvironment.getApplication().resources

/** Lint finds missing texts. This finds missing languages, and examples that are no queries in their language. */
@RunWith(RobolectricTestRunner::class)
class TranslationsTest {

    @Test
    @Config(qualifiers = "b+zh+Hant+TW")
    fun `Chinese has texts in both scripts`() {
        assertEquals("zh", resources.getString(R.string.language))
        assertEquals("歷史記錄", resources.getString(R.string.history))
        assertExamplesFit(ULocale("zh_Hant_TW"))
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
}

/**
 * The same for every language. A test process takes whole classes, so each class below has a part of the languages, and
 * several processes can share them.
 */
@RunWith(RobolectricTestRunner::class)
abstract class TranslationsOfLanguagesTest(private val part: Int) {
    @Test
    fun `the app has texts and examples in every language of the queries`() {
        supportedLanguages().filterIndexed { index, _ -> index % PARTS == part }.forEach { language ->
            RuntimeEnvironment.setQualifiers(language)
            assertEquals(language, resources.getString(R.string.language))
            assertExamplesFit(ULocale.addLikelySubtags(ULocale(language)))
        }
    }

    /** The parts are numbered from 0 on, and there is a class for each of them. */
    @Test
    fun `no language is left out`() {
        assertTrue(part in 0..<PARTS)
        Class.forName("net.akazakov.unitcast.TranslationsOfLanguages${(part + 1) % PARTS}Test")
    }

    private companion object {
        const val PARTS = 4
    }
}

class TranslationsOfLanguages0Test : TranslationsOfLanguagesTest(0)

class TranslationsOfLanguages1Test : TranslationsOfLanguagesTest(1)

class TranslationsOfLanguages2Test : TranslationsOfLanguagesTest(2)

class TranslationsOfLanguages3Test : TranslationsOfLanguagesTest(3)

/**
 * Every example has an answer where people speak the language, in the country of [place]. The first one is money from
 * abroad, and the main answer what it is worth there.
 */
private fun assertExamplesFit(place: ULocale) {
    val home = Locale.Builder().setLanguage(place.language).setRegion(place.country).build()
    val language = resources.getString(R.string.language)
    val examples = resources.getStringArray(R.array.examples).toList()
    assertTrue("$home has ${examples.size} examples", examples.size <= MOST_EXAMPLES)
    val results = examples.map { query ->
        val outcome = outcomeOf(query, calculated(query, language = language, home = home))
        assertTrue("$home: $query", outcome is Outcome.Success)
        (outcome as Outcome.Success).result
    }
    val local = Currency.getInstance(home).currencyCode
    assertEquals("$home: ${examples.first()}", local, results.first().answers.first().key)
}
