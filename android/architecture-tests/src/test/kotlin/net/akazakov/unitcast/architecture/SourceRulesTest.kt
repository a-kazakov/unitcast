package net.akazakov.unitcast.architecture

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File

/** The file with the settings of the user. */
private val fileNames = setOf("user")

class SourceRulesTest {
    private val root = File(System.getProperty("unitcast.rootDirectory"))
    private val parser = root.resolve("parser")
    private val core = parser.resolve("core")
    private val rules = parser.resolve("rules")
    private val vocabularies = dataModules.associateWith { vocabulariesOf(it, productionClasses, ROOT_PACKAGE) }
    private val forbidden = ForbiddenWords(vocabularies.values.flatten())

    @Test
    fun `parser sources are really read`() {
        assertTrue(mainSources(core).isNotEmpty())
        assertTrue(mainSources(rules).isNotEmpty())
        assertTrue((sources(rules) - mainSources(rules).toSet()).isNotEmpty())
    }

    @Test
    fun `the parser names no unit, currency or dimension`() {
        val found = violationsIn(parser, sources(parser), forbidden::inFile)

        assertEquals(emptyMap<String, List<String>>(), found)
    }

    /** What a unit is good for is a mark in the data. Code that names one works for this one only. */
    @Test
    fun `no module but those with the data names a unit or a currency`() {
        val modules = modulePolicies.keys - dataModules
        val found = modules.associateWith { module ->
            val directory = root.resolve(module.trim(':').replace(':', '/'))
            val files = mainSources(directory).filter { it.extension == "kt" }
            violationsIn(directory, files) { _, content -> forbidden.inLiterals(content) - fileNames }
        }

        assertEquals(emptyMap<String, Any>(), found.filterValues { it.isNotEmpty() })
    }

    @Test
    fun `violation - code that names a unit or a currency`() {
        assertEquals(listOf("USD"), forbidden.inLiterals("""private val base = "USD" // the base"""))
        assertEquals(listOf("kelvin"), forbidden.inLiterals("""val coldest = unit("kelvin")"""))
        assertEquals(listOf("$"), forbidden.inLiterals("""if (text.startsWith('$')) return"""))
        assertEquals(listOf("mile/hour"), forbidden.inLiterals("""UnitData.expression("mile/hour")"""))
        assertEquals(emptyList<String>(), forbidden.inLiterals("/** 5 km + 3 km is 8 km. */ val sum = 8 // km"))
        assertEquals(emptyList<String>(), forbidden.inLiterals("""error("no such time of day")"""))
    }

    @Test
    fun `the words that guard the parser include those that hand-written lists missed`() {
        missedRequests.forEach { (request, expected) ->
            assertEquals(expected.toSet(), forbidden.inText(request).toSet().intersect(expected.toSet()), request)
        }
    }

    @Test
    fun `the core does not branch on a word`() {
        val found = violationsIn(core, mainSources(core)) { _, content -> wordBranchesIn(content) }

        assertEquals(emptyMap<String, List<String>>(), found)
    }

    @Test
    fun `violation - unit names in a parser test and its data, next to a clean file of the same name`(
        @TempDir directory: File,
    ) {
        directory.write("rules/src/test/kotlin/a/Rule.kt", """val request = "8 oz to liters"""")
        directory.write("rules/src/test/kotlin/b/Rule.kt", """val request = "8 blips in blops"""")
        directory.write("rules/src/test/resources/requests.txt", "8 oz\n5 kg")
        directory.write("rules/build/Rule.kt", "val generated = \"mile\"")

        assertEquals(
            mapOf(
                "rules/src/test/kotlin/a/Rule.kt" to listOf("oz", "liters"),
                "rules/src/test/resources/requests.txt" to listOf("oz", "kg"),
            ),
            violationsIn(directory, sources(directory), forbidden::inFile),
        )
    }

    @Test
    fun `violation - the core branches on a word`() {
        assertEquals(1, wordBranchesIn("""if (token.text == "per") divide()""").size)
        assertEquals(1, wordBranchesIn("""if ("per" != token.text) divide()""").size)
        assertEquals(1, wordBranchesIn("when (text) { \"at\" -> rate() }").size)
        assertEquals(1, wordBranchesIn("when (char) { 'x' -> multiply() }").size)
        assertEquals(1, wordBranchesIn("""if (token.equals("per", ignoreCase = true)) divide()""").size)
        assertEquals(1, wordBranchesIn("""if ("per".contentEquals(token)) divide()""").size)
        assertEquals(1, wordBranchesIn("""if (token.text in setOf("at", "per")) divide()""").size)
        assertEquals(1, wordBranchesIn("""val operations = mapOf<String, Int>("per" to 1)""").size)
    }

    @Test
    fun `ordinary code is not a violation`() {
        val source =
            """
            /** The second operand; its length is the length of the span. */
            val pair = left to right
            val signs = setOf("+", "(")
            if (char == '+' || char == '(' || char == '\n') return pair.second
            require(start <= end) { "start is after end" }
            """.trimIndent()

        assertEquals(emptyList<String>(), forbidden.inKotlin(source))
        assertEquals(emptyList<String>(), wordBranchesIn(source))
    }

    private fun File.write(path: String, text: String) {
        resolve(path).apply { parentFile.mkdirs() }.writeText(text)
    }
}
