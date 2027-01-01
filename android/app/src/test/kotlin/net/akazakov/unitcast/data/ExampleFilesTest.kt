package net.akazakov.unitcast.data

import kotlinx.coroutines.runBlocking
import net.akazakov.unitcast.supportedLanguages
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
class ExampleFilesTest {
    private val files = ExampleFiles(RuntimeEnvironment.getApplication()) { null }

    /** The folder of the file with most of the drawn lines. */
    private fun languageOf(active: List<String>?): String {
        val drawn = runBlocking { (0 until 20).flatMap { files.draw(active, it) } }.map { "${it.group} ${it.query}" }
        return File("src/main/res").list().orEmpty().filter { it.startsWith("raw") }
            .maxBy { folder -> linesOf(folder).count { it in drawn } }
    }

    private fun linesOf(folder: String) = File("src/main/res/$folder/examples.txt").readLines().drop(1).toSet()

    @Test
    fun `the examples are in the language of the app if it is active, and otherwise in the first active one`() {
        assertEquals("raw", languageOf(null))
        assertEquals("raw", languageOf(listOf("ja", "en")))
        assertEquals("raw-ja", languageOf(listOf("ja", "de")))
        assertEquals("raw", languageOf(listOf("en")))
    }

    @Test
    fun `every language has its own file`() {
        val old = mapOf("en" to "raw", "he" to "raw-iw", "id" to "raw-in")
        supportedLanguages().forEach { assertEquals(old[it] ?: "raw-$it", languageOf(listOf(it))) }
    }

    @Test
    @Config(qualifiers = "b+zh+Hant+TW")
    fun `Chinese has examples in both scripts`() = assertEquals("raw-b+zh+Hant", languageOf(listOf("zh")))

    @Test
    @Config(qualifiers = "b+sr+Latn")
    fun `Serbian has examples in both scripts`() = assertEquals("raw-b+sr+Latn", languageOf(listOf("en", "sr")))
}
