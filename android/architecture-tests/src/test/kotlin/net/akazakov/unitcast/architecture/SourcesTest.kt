package net.akazakov.unitcast.architecture

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import java.io.File

class SourcesTest {
    private val kinds = listOf("Quantity", "FromNow", "Unix")

    /** The cases that are not like the others. */
    private fun List<Case>.found() = filter { it.shape != null }

    private fun source(text: String) = listOf(Source("Some.kt", text))

    @Test
    fun `each special case of the app has its reason in the list`() {
        val repository = File(System.getProperty("unitcast.repository"))
        val list = repository.resolve("core/data/test/differences.txt").readText()

        assertEquals(emptyList<String>(), differences(sourceCases(repository), list))
    }

    @Test
    fun `violation - a class implements an interface of the platform`() {
        val sources =
            source(
                """
                import androidx.compose.ui.platform.TextToolbar
                import android.app.Application
                internal class Bar<T : Any>(private val size: Int = maxOf(1, 2)) :
                    Application(), TextToolbar {
                """.trimIndent(),
            )

        assertEquals(listOf(Case("implements", "Bar", "TextToolbar")), platformCases(sources).found())
    }

    @Test
    fun `violation - an object without a name implements an interface of the platform`() {
        val sources = source("import androidx.compose.ui.platform.TextToolbar\nval bar = object : TextToolbar {\n}")

        assertEquals(
            listOf(Case("implements", "an object in Some.kt", "TextToolbar")),
            platformCases(sources).found(),
        )
    }

    @Test
    fun `violation - a class extends a platform class that handles the input`() {
        val sources =
            source(
                """
                import android.view.inputmethod.InputConnectionWrapper as Wrapper
                class Typed : Wrapper(null, true)
                class Input : android.view.inputmethod.InputConnectionWrapper(null, true)
                """.trimIndent(),
            )

        assertEquals(
            listOf(
                Case("extends", "Typed", "Wrapper"),
                Case("extends", "Input", "android.view.inputmethod.InputConnectionWrapper"),
            ),
            platformCases(sources).found(),
        )
    }

    @Test
    fun `violation - a replacement clipboard for everything below`() {
        val sources =
            source(
                """
                import androidx.compose.ui.platform.Clipboard
                import androidx.compose.ui.platform.LocalClipboard

                @Composable
                fun PlainCopies(content: @Composable () -> Unit) {
                    val plain = PlainClipboard(LocalClipboard.current)
                    CompositionLocalProvider(LocalClipboard provides plain, content = content)
                }

                private class PlainClipboard(clipboard: Clipboard) : Clipboard by clipboard
                """.trimIndent(),
            )

        assertEquals(
            listOf(
                Case("implements", "PlainClipboard", "Clipboard"),
                Case("provides", "Some.kt", "LocalClipboard"),
            ),
            platformCases(sources).found(),
        )
    }

    @Test
    fun `violation - a class holds a service of the platform`() {
        val sources =
            source(
                """
                import androidx.compose.ui.platform.Clipboard
                class Copies private constructor(private val clipboard: Clipboard, val count: Int) : Shared by shared
                """.trimIndent(),
            )

        assertEquals(listOf(Case("holds", "Copies", "Clipboard")), platformCases(sources).found())
    }

    @Test
    fun `ordinary classes and uses of the platform are not special`() {
        val sources =
            source(
                """
                import android.app.Application
                import androidx.compose.ui.platform.Clipboard
                // class Comment : Clipboard {
                class App : Application() {
                    fun copy(clipboard: Clipboard): Clipboard = clipboard
                }
                sealed interface Outcome
                class Success(val text: String) : Outcome
                """.trimIndent(),
            )

        assertEquals(emptyList<Case>(), platformCases(sources).found())
        assertEquals(setOf("App", "Outcome", "Success", "Some.kt"), platformCases(sources).map { it.thing }.toSet())
    }

    @Test
    fun `violation - the app treats one kind of answer in its own way`() {
        val sources = source("val isLater = answer.kind == AnswerKind.FROM_NOW // not AnswerKind.UNIX")

        assertEquals(listOf(Case("names a kind of answer", "FromNow", "Some.kt")), kindCases(sources, kinds).found())
    }

    @Test
    fun `violation - a text and a composable are for one kind of answer`() {
        val sources =
            source("@Composable\nprivate fun UnixNote() = Text(R.string.unix_time)\nfun row() = UnixNote()")
        val strings = """<string name="unix_time">Unix</string><string name="copy">Copy</string>"""

        assertEquals(
            listOf("UnixNote", "unix_time").map { Case("is for a kind of answer", it, "one use") },
            namedCases(sources, strings, kinds).found(),
        )
    }

    @Test
    fun `violation - a language without one of the files, and one in two scripts`() {
        val config = """<locale android:name="en" /><locale android:name="he" />"""
        val texts = listOf("title", "short_description", "full_description")
        val files =
            listOf("app/src/main/res/values/strings.xml", "app/src/main/res/raw/examples.txt") +
                listOf("app/src/main/res/values-iw/strings.xml", "app/src/main/res/values-b+he+Latn/strings.xml") +
                texts.map { "fastlane/metadata/android/en-US/$it.txt" } +
                texts.map { "fastlane/metadata/android/he/$it.txt" }

        assertEquals(
            listOf(
                Case("has", "raw/examples.txt", "missing", "he"),
                Case("has a second script", "values/strings.xml", "Latn", "he"),
            ),
            languageCases(config, files.toSet()).found(),
        )
    }

    @Test
    fun `a listed difference is allowed, and lines of other checks are left alone`() {
        val cases = listOf(Case("holds", "A", "Clipboard"), Case("holds", "B", null))

        assertEquals(
            emptyList<String>(),
            differences(cases, "line | holds | Clipboard | B | - | why\nsources | holds | Clipboard | A | - | why"),
        )
    }

    @Test
    fun `violation - a difference without a line`() {
        assertEquals(
            listOf("New: sources | holds | Clipboard | A | - | "),
            differences(listOf(Case("holds", "A", "Clipboard")), ""),
        )
    }

    @Test
    fun `violation - lines that no longer match`() {
        val cases = listOf(Case("holds", "A", "Clipboard"), Case("holds", "B", null))
        val expected =
            mapOf(
                "sources | holds | Clipboard | * | - | why" to "Change the list, B is like all others",
                "sources | holds | Focus | A | - | why" to "Remove `Focus`",
                "sources | holds | Clipboard | A; C | - | why" to "Remove `C`",
                "sources | holds | Clipboard | * -B -C | - | why" to "Remove `C`",
                "sources | holds | Clipboard | C | - | why" to "Remove `the whole line`",
            )

        expected.forEach { (line, problem) ->
            val found = differences(cases, line)
            assertEquals(true, found.any { it.startsWith(problem) }, "$line: $found")
        }
    }
}
