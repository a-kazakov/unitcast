package net.akazakov.unitcast.data

import net.akazakov.unitcast.supportedLanguages
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** Longer ones would be too small on a narrow phone. */
private const val LONGEST = 42

/** Three digits after a point that are decimals, as in `0.375`. */
private val decimals = Regex("""\b0\.\d{3}\b""")

/** Resources of Android have older codes for two languages, and a script only where a language has two. */
private val languagesOfFolders = mapOf("" to "en", "-iw" to "he", "-in" to "id")

/** What the lists may contain and how lines are drawn. `tests/android.rs` of the engine calculates all of them. */
class ExamplePoolTest {
    private val resources = File("src/main/res")
    private val pools = resources.list().orEmpty().filter { it.startsWith("raw") }.map { it.removePrefix("raw") }
        .associateWith { poolOf(it, '.') }

    private fun linesOf(file: String) = resources.resolve(file).readLines()

    private fun poolOf(folder: String, separator: Char) =
        ExamplePool(linesOf("raw/shared_examples.txt"), linesOf("raw$folder/examples.txt"), separator)

    @Test
    fun `every language of the queries has examples, in each of its scripts`() {
        val languages = pools.keys.map {
            languagesOfFolders[it] ?: it.removePrefix("-b+").removePrefix("-").substringBefore('+')
        }
        assertEquals(supportedLanguages().toSet(), languages.toSet())
        val texts = resources.listFiles { folder -> folder.resolve("strings.xml").exists() }.orEmpty()
        assertEquals(texts.map { it.name.removePrefix("values") }.toSet(), pools.keys)
    }

    @Test
    fun `the lines for all languages name only the currencies of the start and the one of the country`() {
        val others = setOf("BTU", "UTC")
        val names = linesOf("raw/shared_examples.txt").filterNot { it.startsWith("#") }
            .flatMap { line -> Regex("[A-Z]{3}|\\{.*?\\}").findAll(line).map { it.value } }.toSet() - others
        assertEquals(setOf("USD", "EUR", "JPY", "GBP", "CNY", "{currency}"), names)
    }

    @Test
    fun `a number in a line in words has a decimal point, and nothing between its thousands`() {
        val other = Regex("""\d,\d|\d[.\u00a0\u202f ]\d{3}(?!\d)""")
        val wrong = pools.keys.flatMap { linesOf("raw$it/examples.txt") }
            .filter { other.containsMatchIn(it.drop(2)) && !decimals.containsMatchIn(it) }
        assertEquals(emptyList<String>(), wrong)
    }

    @Test
    fun `the examples are short, and none is there twice`() = pools.forEach { (folder, pool) ->
        val all = pool.all("INR")
        assertEquals(folder, emptyList<Example>(), all.filter { lettersOf(it.query) > LONGEST })
        assertEquals(folder, emptySet<String>(), all.groupBy { it.query }.filter { it.value.size > 1 }.keys)
    }

    /** A mark above or below a letter takes no place of its own. */
    private fun lettersOf(text: String) = text.count { it.category != CharCategory.NON_SPACING_MARK }

    @Test
    fun `a draw has one example of each group first, and the unique ones before the others`() {
        pools.values.forEach { pool ->
            repeat(50) { number ->
                val drawn = pool.draw(number, currency = null)
                assertEquals(MOST_EXAMPLES, drawn.distinct().size)
                assertEquals(listOf(1, 5, 8), drawn.take(3).map { it.group })
                assertEquals((1..8).toList(), drawn.take(8).map { it.group }.sorted())
            }
        }
    }

    @Test
    fun `the same number draws the same examples, and another one other examples`() {
        val pool = pools.getValue("")
        assertEquals(pool.draw(7, "USD"), poolOf("", '.').draw(7, "USD"))
        assertNotEquals(pool.draw(7, "USD"), pool.draw(8, "USD"))
    }

    @Test
    fun `any example can be drawn, in words more often`() {
        val pool = pools.getValue("")
        listOf(null, "INR").forEach { currency ->
            val drawn = (0 until 5_000).flatMap { pool.draw(it, currency) }.toSet()
            assertEquals(pool.all(currency).toSet(), drawn)
        }
    }

    @Test
    fun `the currency of the country is drawn often, but not at every start`() {
        val pool = pools.getValue("")
        fun share(currency: String?) = (0 until 1_000).count { number ->
            pool.draw(number, currency).any { "INR" in it.query }
        }
        assertEquals(0, share(null))
        assertTrue("${share("INR")}", share("INR") in 200..800)
    }

    @Test
    fun `a currency is not converted to itself, and the lines for one are only for a country that has one`() {
        val pool = ExamplePool(listOf("2 5 USD > {currency}", "2 8 {currency} / 4"), listOf("target: {a} in {b}"), '.')
        assertEquals(listOf("5 USD in INR", "8 INR / 4"), pool.all("INR").map { it.query })
        assertEquals(listOf("8 USD / 4"), pool.all("USD").map { it.query })
        assertEquals(emptyList<Example>(), pool.all(null))
    }

    @Test
    fun `a target and a decimal number are written as the language and the country write them`() {
        val shared = listOf("# a comment", "5 3.4 kg > lb+oz", "3 sqrt(2)")
        val pool = ExamplePool(shared, listOf("target: {a}を{b}に", "3 6.4の15%"), ',')
        assertEquals(listOf(Example(5, "3,4 kgをlb+ozに"), Example(3, "sqrt(2)"), Example(3, "6,4の15%")), pool.all(null))
    }
}
