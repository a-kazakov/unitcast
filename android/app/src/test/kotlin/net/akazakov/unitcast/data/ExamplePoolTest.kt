package net.akazakov.unitcast.data

import kotlinx.coroutines.runBlocking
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

/** Android resources have older codes for two languages, and a script only where a language has two. */
private val languagesOfFolders = mapOf("" to "en", "-iw" to "he", "-in" to "id")

/** What the lists may contain and how lines are drawn. `tests/android.rs` of the engine calculates all of them. */
class ExamplePoolTest {
    private val resources = File("src/main/res")
    private val pools = resources.list().orEmpty().filter { it.startsWith("raw") }.map { it.removePrefix("raw") }
        .associateWith { poolOf(it, '.') }

    private fun linesOf(file: String) = resources.resolve(file).readLines()

    private fun poolOf(folder: String, separator: Char) =
        ExamplePool(linesOf("raw/shared_examples.txt"), linesOf("raw$folder/examples.txt"), separator)

    private fun ExamplePool.drawn(number: Int, currency: String?) =
        runBlocking { draw(number, currency) { examples -> examples } }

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
    fun `the lines for all languages name only the starting currencies and the one of the country`() {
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
    fun `the examples are short, and none appears twice`() = pools.forEach { (folder, pool) ->
        val all = pool.all("INR")
        assertEquals(folder, emptyList<Example>(), all.filter { lettersOf(it.query) > LONGEST })
        assertEquals(folder, emptySet<String>(), all.groupBy { it.query }.filter { it.value.size > 1 }.keys)
        val inWords = all.filterNot { it.isShared }.groupBy { wordsOf(it.query).lowercase() to it.group }
        assertEquals(folder, emptyList<List<Example>>(), inWords.values.filter { it.size > 1 })
    }

    private fun wordsOf(text: String) = text.replace(Regex("""\p{Nd}+([.,:]\p{Nd}+)*|\s"""), "")

    /** A mark above or below a letter takes no space of its own. */
    private fun lettersOf(text: String) = text.count { it.category != CharCategory.NON_SPACING_MARK }

    @Test
    fun `a draw has one example of each group first, and then a second one of each`() {
        pools.values.forEach { pool ->
            repeat(50) { number ->
                val drawn = pool.drawn(number, currency = null)
                assertEquals(MOST_EXAMPLES, drawn.distinct().size)
                assertEquals(listOf(1, 5, 8), drawn.take(3).map { it.group })
                drawn.chunked(8).dropLast(1).forEach { round ->
                    assertEquals((1..8).toList(), round.map { it.group }.sorted())
                }
                assertEquals("four different groups", 4, drawn.drop(16).map { it.group }.toSet().size)
            }
        }
    }

    /** Each of the eight groups should have half of the draws, as four places are left. */
    @Test
    fun `every group gets the places after the whole rounds equally often`() {
        val pool = pools.getValue("")
        val last = (0 until 2_000).flatMap { number -> pool.drawn(number, "INR").drop(16).map { it.group } }
        val counts = last.groupingBy { it }.eachCount()
        assertEquals((1..8).toSet(), counts.keys)
        assertTrue("$counts", counts.values.all { it in 900..1_100 })
    }

    @Test
    fun `two examples of a draw differ in more than their numbers and spaces`() = pools.forEach { (folder, pool) ->
        repeat(20) { number ->
            val words = pool.drawn(number, "INR").map { wordsOf(it.query) }
            assertEquals("$folder, $number", words.distinct(), words)
        }
    }

    @Test
    fun `a number is left out of the comparison in every script, even next to a letter`() {
        val others = (1..8).flatMap { group ->
            listOf("m", "kg", "s").map { "$group 5 $it" + "x".repeat(group) }
        }
        // One letter of each script.
        val letters = "aαаաაאاअঅਅઅଅஅఅಅഅඅกກကកአあ一가"
        val attached = letters.map { "${it}3 * 2" to "${it}10 * 45" }
        val separate = listOf("1h30 * 4" to "1.5 h * 3", "22/7" to "72 / 7", "-5 °C" to "2.5 °C")
        (attached + separate).forEach { (one, other) ->
            val pool = ExamplePool(others, listOf("target: {a} in {b}", "4 $one", "4 $other"), '.')
            val draws = (0 until 100).map { number -> pool.drawn(number, null).map { it.query } }
            assertTrue("$one and $other are never drawn", draws.any { one in it } && draws.any { other in it })
            assertTrue("$one and $other", draws.none { one in it && other in it })
        }
    }

    @Test
    fun `the same number draws the same examples, and a different one different ones`() {
        val pool = pools.getValue("")
        assertEquals(pool.drawn(7, "USD"), poolOf("", '.').drawn(7, "USD"))
        assertNotEquals(pool.drawn(7, "USD"), pool.drawn(8, "USD"))
    }

    @Test
    fun `examples that are long after the symbols are replaced give way to shorter ones`() {
        val pool = pools.getValue("")
        fun lengths(suffix: String) = (0 until 50).map { number ->
            val drawn = runBlocking {
                pool.draw(number, null) { lines ->
                    lines.map { if (it.isShared) it.copy(query = it.query + suffix) else it }
                }
            }
            drawn.sumOf { it.query.removeSuffix(suffix).length }
        }.sum()
        assertTrue(lengths("x".repeat(6)) < lengths(""))
    }

    @Test
    fun `any example can be drawn, in words more often`() {
        val pool = pools.getValue("")
        listOf(null, "INR").forEach { currency ->
            val drawn = (0 until 5_000).flatMap { pool.drawn(it, currency) }.toSet()
            assertEquals(pool.all(currency).toSet(), drawn)
        }
    }

    @Test
    fun `the currency of the country is drawn often, but not at every start`() {
        val pool = pools.getValue("")
        fun share(currency: String?) = (0 until 1_000).count { number ->
            pool.drawn(number, currency).any { "INR" in it.query }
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
        val expected = listOf(
            Example(5, "3,4 kgをlb+ozに", isShared = true),
            Example(3, "sqrt(2)", isShared = true),
            Example(3, "6,4の15%"),
        )
        assertEquals(expected, pool.all(null))
    }
}
