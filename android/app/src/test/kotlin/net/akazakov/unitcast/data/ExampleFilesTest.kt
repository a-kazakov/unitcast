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

/** An accent, which does not make the text wider. */
private const val MARK = "\u0301"

@RunWith(RobolectricTestRunner::class)
class ExampleFilesTest {
    private val files = ExampleFiles(RuntimeEnvironment.getApplication(), { _, queries -> queries }) { null }

    /** The folder of the file with most of the drawn lines. */
    private fun folderOf(language: String): String {
        val drawn = runBlocking { (0 until 20).flatMap { files.draw(listOf(language), it) } }
            .map { "${it.group} ${it.query}" }
        return File("src/main/res").list().orEmpty().filter { it.startsWith("raw") }
            .maxBy { folder -> linesOf(folder).count { it in drawn } }
    }

    private fun linesOf(folder: String) = File("src/main/res/$folder/examples.txt").readLines().drop(1).toSet()

    @Test
    fun `only the lines for all languages get the symbols of the first language`() {
        val asked = mutableListOf<List<String>>()
        val marked = ExampleFiles(
            RuntimeEnvironment.getApplication(),
            { languages, queries -> queries.map { it + MARK }.also { asked += languages } },
        ) { null }
        val languages = listOf("ja", "en")
        val drawn = runBlocking { files.draw(languages, 1) }
        val own = runBlocking { marked.draw(languages, 1) }
        assertEquals(drawn.map { if (it.isShared) it.copy(query = it.query + MARK) else it }, own)
        assertEquals(setOf(false, true), own.map { it.isShared }.toSet())
        assertEquals(setOf(languages), asked.toSet())
        // The same ones are not asked for again.
        asked.clear()
        assertEquals(own, runBlocking { marked.draw(languages, 1) })
        assertEquals(emptyList<List<String>>(), asked)
    }

    @Test
    fun `every language has its own file`() {
        val old = mapOf("en" to "raw", "he" to "raw-iw", "id" to "raw-in")
        supportedLanguages().forEach { assertEquals(old[it] ?: "raw-$it", folderOf(it)) }
    }

    @Test
    @Config(qualifiers = "b+zh+Hant+TW")
    fun `Chinese has examples in both scripts`() = assertEquals("raw-b+zh+Hant", folderOf("zh"))

    @Test
    @Config(qualifiers = "b+zh+Hant+TW")
    fun `the language of the app plays no part`() {
        assertEquals("raw", folderOf("en"))
        assertEquals("raw-ja", folderOf("ja"))
    }

    @Test
    @Config(qualifiers = "b+sr+Latn")
    fun `Serbian has examples in both scripts`() = assertEquals("raw-b+sr+Latn", folderOf("sr"))
}
