package net.akazakov.unitcast.data

import android.view.inputmethod.InputMethodSubtype
import android.view.inputmethod.InputMethodSubtype.InputMethodSubtypeBuilder
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import net.akazakov.unitcast.R
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** Knows some languages, on a device in English without keyboards. */
internal fun languagesFor(
    userData: UserData,
    system: () -> List<String> = { emptyList() },
    shown: () -> String = { "en" },
    keyboards: () -> List<String> = { emptyList() },
) = Languages(
    userData,
    { tag -> tag.substringBefore('-').takeIf { it in setOf("ar", "de", "en", "ja", "pt", "zh") } },
    shown,
    keyboards,
    system,
)

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
class LanguagesTest {
    @get:Rule
    val folder = TemporaryFolder()

    private fun TestScope.userData() = UserData(
        PreferenceDataStoreFactory.create(scope = backgroundScope) { folder.root.resolve("user.preferences_pb") },
        backgroundScope,
        FakeUsage,
    )

    @Test
    fun `the device decides at the first start only`() = runTest(UnconfinedTestDispatcher()) {
        val data = userData()
        var keyboards = listOf("ja-JP", "en-US", "tlh", "en-GB")
        languagesFor(data, shown = { "ja" }) { keyboards }.setUp()
        assertEquals(listOf("ja", "en"), data.languages.first())

        // The next start, with another keyboard and another language of the interface.
        keyboards = listOf("de-DE") + keyboards
        val languages = languagesFor(data, shown = { "ar" }) { keyboards }
        languages.setUp()
        assertEquals(listOf("ja", "en"), languages.active.first())
    }

    /** The first list with the language that the texts of the app have on this device. */
    private fun assertFirstList(expected: List<String>, vararg keyboards: String) =
        runTest(UnconfinedTestDispatcher()) {
            val shown = { RuntimeEnvironment.getApplication().getString(R.string.language) }
            val languages = languagesFor(userData(), shown = shown) { keyboards.toList() }
            languages.setUp()
            assertEquals(expected, languages.active.first())
        }

    @Test
    @Config(qualifiers = "de-rDE")
    fun `the language of the interface goes before the keyboards, which keep their order`() {
        assertFirstList(listOf("de", "ja", "en"), "ja-JP", "en-US", "de-DE", "en-GB")
    }

    @Test
    @Config(qualifiers = "de-rDE")
    fun `the language of the interface needs no keyboard`() {
        assertFirstList(listOf("de", "ja", "en"), "ja-JP", "en-US")
    }

    @Test
    @Config(qualifiers = "pt-rBR")
    fun `Portuguese of Brazil and of Portugal are one language`() {
        assertFirstList(listOf("pt", "en"), "en-US", "pt-PT", "pt")
    }

    @Test
    @Config(qualifiers = "b+zh+Hant+TW")
    fun `Chinese in both scripts is one language`() = assertFirstList(listOf("zh", "en"), "en-US", "zh", "zh-Hans-CN")

    @Test
    fun `a choice of the user stays, and nobody asks for the keyboards`() = runTest(UnconfinedTestDispatcher()) {
        val languages = languagesFor(userData()) { error("asked") }
        languages.choose(listOf("en"))
        languages.setUp()
        assertEquals(listOf("en"), languages.active.first())
    }

    @Test
    fun `without a known keyboard there are the languages of the system and English`() =
        runTest(UnconfinedTestDispatcher()) {
            val system = { listOf("de-AT", "tlh") }
            val languages = languagesFor(userData(), system, shown = { "de" }) { listOf("tlh") }
            languages.setUp()
            assertEquals(listOf("de", "en"), languages.active.first())
        }

    /** What Gboard and the voice input of Google report, and a keyboard that has only a locale. */
    @Test
    fun `the tags are those of the keyboards`() {
        val subtypes = listOf(
            subtype("en-US", "en_US"),
            subtype("es-419", "es_US"),
            subtype("", "", mode = "voice"),
            subtype("", "ja_JP"),
        )
        assertEquals(listOf("en-US", "es-419", "ja-JP"), tagsOf(subtypes))
    }

    @Suppress("DEPRECATION")
    private fun subtype(tag: String, locale: String, mode: String = "keyboard"): InputMethodSubtype =
        InputMethodSubtypeBuilder().setLanguageTag(tag).setSubtypeLocale(locale).setSubtypeMode(mode).build()
}
