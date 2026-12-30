package net.akazakov.unitcast.data

import android.view.inputmethod.InputMethodSubtype
import android.view.inputmethod.InputMethodSubtype.InputMethodSubtypeBuilder
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** Knows Arabic, English, German and Japanese, on a device without keyboards. */
internal fun TestScope.followingLanguages(
    userData: UserData,
    system: () -> List<String> = { emptyList() },
    keyboards: () -> List<String> = { emptyList() },
) = Languages(
    userData,
    backgroundScope,
    { tag -> tag.substringBefore('-').takeIf { it in setOf("ar", "de", "en", "ja") } },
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
    )

    @Test
    fun `the languages follow the keyboards until the user changes them`() = runTest(UnconfinedTestDispatcher()) {
        var keyboards = listOf("ja-JP", "en-US", "tlh", "en-GB")
        val languages = followingLanguages(userData()) { keyboards }
        languages.followDevice()
        assertEquals(listOf("ja", "en"), languages.active.first())

        keyboards = listOf("de-DE") + keyboards
        languages.followDevice()
        assertEquals(listOf("de", "ja", "en"), languages.active.first())

        languages.choose(listOf("en"))
        languages.followDevice()
        assertEquals(listOf("en"), languages.active.first())
    }

    @Test
    fun `without a known keyboard there are the languages of the system and English`() =
        runTest(UnconfinedTestDispatcher()) {
            val languages = followingLanguages(userData(), system = { listOf("de-AT", "tlh") }) { listOf("tlh") }
            languages.followDevice()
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
