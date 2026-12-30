package net.akazakov.unitcast.corpus

import net.akazakov.unitcast.parser.core.ParseResult
import net.akazakov.unitcast.parser.core.catalog.UnitReading
import net.akazakov.unitcast.parser.core.tree.Quantity
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** Signs that are a currency only before the number. After it they are another unit or nothing. */
private val onlyBefore = setOf("R", "K", "L", "Q", "P", "D", "MK", "S/")

/** Goes through all currencies in circulation, see `currencies-in-use.txt`. */
class CurrenciesTest {
    private class Row(val code: String, val sign: String, val name: String)

    private val rows = readResource("currencies-in-use.txt").lines().filter { it.isNotBlank() && !it.startsWith("#") }
        .map { line -> line.split("|").let { (code, sign, name) -> Row(code, sign, name) } }

    @Test
    fun `every currency has a rate and is read by its code on both sides of the number`() {
        assertTrue(rows.size > 145) { "only ${rows.size} currencies" }
        assertEquals(emptyList<String>(), rows.map { it.code }.filter { corpusRates.perDollar(it) == null })

        val problems = rows.flatMap { row ->
            val code = row.code
            val inLowerCase = code.lowercase()
            val asFirst = listOf("10 $code", "$code 10", "${inLowerCase}10").filter {
                readingsOf(it).firstOrNull() !=
                    code
            }
            // 10 cup are cups first.
            asFirst + listOf("10$inLowerCase").filter { code !in readingsOf(it) }
        }
        assertEquals(emptyList<String>(), problems)
    }

    @Test
    fun `every sign and short name is read as its currency or offers it`() {
        val problems = rows.flatMap { row ->
            val signs = when (row.sign) {
                "" -> emptyList()
                in onlyBefore -> listOf("${row.sign}10", "${row.sign} 10")
                else -> listOf("${row.sign}10", "${row.sign} 10", "10${row.sign}", "10 ${row.sign}")
            }
            val names = listOf("10 ${row.name}", "10 ${row.name.uppercase()}")
            (signs + names).filter { row.code !in readingsOf(it) }.map { "$it is not ${row.code}: ${readingsOf(it)}" }
        }
        assertEquals(emptyList<String>(), problems)
    }

    /** The unit of an amount, then the other units that its word can mean. */
    private fun readingsOf(text: String): List<String> {
        val result = RealWorld.parse(text) as? ParseResult.Success ?: return emptyList()
        val unit = (result.tree as? Quantity)?.unit?.factors?.singleOrNull()?.unit?.id
        val others = result.ambiguousWords.flatMap { it.options }.map { (it as UnitReading).factors.first().unit.id }
        return listOfNotNull(unit) + others
    }
}
